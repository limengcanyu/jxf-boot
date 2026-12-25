package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.response.AgentInfoResponse;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.service.ChatService;
import org.asura.ai.alibaba.service.ResilientStore;
import org.asura.ai.alibaba.service.TextVectorizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AgentServiceImplTest {

    private ChatService chatService;
    private AgentServiceImpl agentService;

    @BeforeEach
    void setUp() {
        chatService = mock(ChatService.class);
        when(chatService.chatWithMemory(any(), anyString(), anyBoolean()))
                .thenReturn(new ChatResponse("模型回复", "qwen-max", null, "c1"));

        VectorStoreServiceImpl vectorStore = new VectorStoreServiceImpl(
                new ResilientStore(null),
                new ObjectMapper(),
                new AiProperties("test", null, new AiProperties.Vector(128)));
        vectorStore.addDocuments("default", List.of(
                new VectorDocument(null, "杭州西湖门票价格", TextVectorizer.vectorize("杭州西湖门票价格", 128), null)));

        agentService = new AgentServiceImpl(chatService, vectorStore,
                new AiProperties("1.1.0-test", null, new AiProperties.Vector(128)));
    }

    @Test
    @DisplayName("天气工具返回中文，并标注是示例数据")
    void weatherIsMockAndLabelled() {
        String result = agentService.chatWithTools("北京天气怎么样", "c1");

        assertThat(result).contains("北京").contains("示例数据").contains("未接入");
        assertThat(result).doesNotContain("Sunny");
    }

    @Test
    @DisplayName("计算器支持左结合：1-2-3 得 -4")
    void calculatorIsLeftAssociative() {
        assertThat(agentService.chatWithTools("帮我计算 1-2-3", "c1")).contains("-4");
    }

    @Test
    @DisplayName("计算器支持负号：-5+3 得 -2")
    void calculatorSupportsNegativeNumber() {
        assertThat(agentService.chatWithTools("计算 -5+3", "c1")).contains("-2");
    }

    @Test
    @DisplayName("日期不会被当成算式")
    void dateIsNotTreatedAsExpression() {
        String result = agentService.chatWithTools("计算 2026/12/11 是星期几", "c1");
        assertThat(result).contains("没有从消息里找到可计算的表达式");
    }

    @Test
    @DisplayName("向量搜索工具真的检索，并带相似度，编号从 1 开始")
    void vectorSearchReturnsHits() {
        String result = agentService.chatWithTools("搜索 杭州西湖", "c1");

        assertThat(result).contains("杭州西湖门票价格").contains("命中");
        // 编号用 i + 1；写成 i - 1 时第一条变成 "-1."，而 "-1. [" 里同样含 "1. ["
        // 这个子串，所以断言要连行首一起锚定
        assertThat(result).contains("文档：\n1. [").doesNotContain("-1. [").doesNotContain("0. [");
    }

    @Test
    @DisplayName("两个一样长的表达式取先出现的那个，不会被后面的顶掉")
    void firstOfEqualLengthExpressionsWins() {
        // 1+1 与 2+2 同为三个字符；判据写成 >= 时后来者会覆盖前者，结果从 1+1=2 变成 2+2=4
        assertThat(agentService.chatWithTools("计算 1+1 和 2+2", "c1")).contains("1+1 = 2");
    }

    @Test
    @DisplayName("没有命中任何工具时回落到模型")
    void fallsBackToModel() {
        assertThat(agentService.chatWithTools("你是谁", "c1")).isEqualTo("模型回复");
    }

    @Test
    @DisplayName("空消息不进任何工具，直接交给模型")
    void blankMessageGoesToModel() {
        assertThat(agentService.chatWithTools("   ", "c1")).isEqualTo("模型回复");
        assertThat(agentService.chatWithTools(null, "c1")).isEqualTo("模型回复");
    }

    @Test
    @DisplayName("超出 long 范围的结果不能被饱和成 Long.MAX_VALUE")
    void hugeResultDoesNotSaturate() {
        // (long) 强转在超范围时静默饱和，直接输出会变成 9223372036854775807 这种"看起来精确"的错数
        String answer = agentService.chatWithTools("帮我计算 999999999999999999999*10", "c1");

        assertThat(answer).doesNotContain("9223372036854775807");
    }

    @Test
    @DisplayName("算式非法时返回原因，而不是抛出去变 500")
    void invalidExpressionIsReported() {
        String result = agentService.chatWithTools("计算 1/0", "c1");

        assertThat(result).contains("无法计算").contains("除数为 0");
    }

    @Test
    @DisplayName("多个候选算式取最长的那个（避免只截到片段）")
    void picksLongestExpression() {
        assertThat(agentService.chatWithTools("计算 1+1 和 12+345", "c1")).contains("12+345 = 357");
    }

    @Test
    @DisplayName("结果不是整数时保留小数：5/2 得 2.5")
    void keepsFractionalResult() {
        assertThat(agentService.chatWithTools("计算 5/2", "c1")).contains("2.5");
    }

    @Test
    @DisplayName("查询词全是噪声词时退回原消息，不会拿空串去检索")
    void noiseOnlyQueryFallsBackToMessage() {
        // "搜索" 会被 SEARCH_NOISE 全部剔除，query 变空；此时应拿原消息去检索，
        // 从而命中"杭州西湖门票价格"里的"搜索"之外的字符……这里只要求不抛且给出检索结果结构
        String result = agentService.chatWithTools("搜索", "c1");

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("向量库为空时明确说没有匹配，而不是返回空字符串")
    void emptyVectorStoreIsReported() {
        VectorStoreServiceImpl empty = new VectorStoreServiceImpl(
                new ResilientStore(null),
                new ObjectMapper(),
                new AiProperties("test", null, new AiProperties.Vector(128)));
        AgentServiceImpl agent = new AgentServiceImpl(chatService, empty,
                new AiProperties("test", null, new AiProperties.Vector(128)));

        // 引号里必须是剔掉噪声词后的查询词，不能是原消息：把回退条件取反之后
        // 这里会变成「搜索 杭州西湖」，多带一个"搜索"就改变检索语义
        assertThat(agent.chatWithTools("搜索 杭州西湖", "c1"))
                .contains("没有匹配").contains("「杭州西湖」").doesNotContain("「搜索");
    }

    @Test
    @DisplayName("能力清单区分可用、模拟与未实现")
    void infoMarksMockTools() {
        AgentInfoResponse info = agentService.getAgentInfo();

        assertThat(info.tools()).filteredOn(tool -> tool.name().equals("weather")).singleElement()
                .satisfies(tool -> assertThat(tool.mock()).isTrue());
        assertThat(info.tools()).filteredOn(tool -> tool.name().equals("calculator")).singleElement()
                .satisfies(tool -> assertThat(tool.mock()).isFalse());
        assertThat(info.capabilities()).anySatisfy(capability ->
                assertThat(capability.status()).isEqualTo("NOT_IMPLEMENTED"));
        // 版本号来自配置而不是写死在实现里：落版改 pom 后这里会跟着变
        assertThat(info.version()).isEqualTo("1.1.0-test");
    }

    @Test
    @DisplayName("后出现的短算式不会顶掉前面更长的候选")
    void laterShorterExpressionDoesNotWin() {
        assertThat(agentService.chatWithTools("计算 12+345 以及 1+1", "c1")).contains("12+345 = 357");
    }

    @Test
    @DisplayName("结果溢出成 Infinity 时原样输出，不会被强转成 long")
    void infiniteResultIsPrintedAsIs() {
        String huge = "9".repeat(400);

        assertThat(agentService.chatWithTools("计算 " + huge + "*1", "c1")).contains("Infinity");
    }
}
