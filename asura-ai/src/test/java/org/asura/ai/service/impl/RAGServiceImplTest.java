package org.asura.ai.service.impl;

import org.asura.ai.entity.ConversationMemory;
import org.asura.ai.mapper.ConversationMemoryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RAG 服务的两条路径：有模型、没模型。
 *
 * <p>"没模型"不是异常场景而是正常场景——没有 API key 时应用仍要能起来，
 * 问答降级成"只回检索片段"，这条路径必须能跑通，否则本地演示直接 500。
 */
class RAGServiceImplTest {

    private final VectorStore vectorStore = mock(VectorStore.class);
    private final ConversationMemoryMapper memoryMapper = mock(ConversationMemoryMapper.class);
    private final ChatModel chatModel = mock(ChatModel.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ChatModel> modelProvider = mock(ObjectProvider.class);

    private RAGServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RAGServiceImpl();
        ReflectionTestUtils.setField(service, "vectorStore", vectorStore);
        ReflectionTestUtils.setField(service, "conversationMemoryMapper", memoryMapper);
        ReflectionTestUtils.setField(service, "chatModelProvider", modelProvider);
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(new Document("订单超过 30 天不予退货。")));
    }

    /** 模型返回固定文本。 */
    private void withChatModel(String answer) {
        when(modelProvider.getIfAvailable()).thenReturn(chatModel);
        // ChatClient 每次请求都会读模型的默认选项并 mutate 一份，返回 null 会 NPE
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage(answer)))));
        service.initChatClient();
    }

    // ------------------------------------------------------------ 无模型

    @Test
    @DisplayName("没有 ChatModel 时降级为只回检索片段，而不是报错")
    void fallsBackToRetrievedSnippetsWithoutModel() {
        when(modelProvider.getIfAvailable()).thenReturn(null);
        service.initChatClient();

        String answer = service.ask("退货期限是多久");

        assertThat(answer).startsWith("【未配置模型】");
        assertThat(answer)
                .as("降级时必须仍然把召回内容带出来，否则调参无从下手")
                .contains("订单超过 30 天不予退货。");
    }

    // ------------------------------------------------------------ 有模型

    @Test
    @DisplayName("有模型时把检索内容塞进提示词，并原样返回模型回答")
    void passesRetrievedContentIntoPrompt() {
        withChatModel("30 天以内可以退。");

        String answer = service.ask("退货期限是多久");

        assertThat(answer).isEqualTo("30 天以内可以退。");
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String promptText = captor.getValue().getContents();
        assertThat(promptText).contains("订单超过 30 天不予退货。");
        assertThat(promptText).contains("退货期限是多久");
    }

    @Test
    @DisplayName("异常没有 message 时回退成异常类型名，不返回\"查询失败: null\"")
    void failureMessageFallsBackToExceptionType() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new IllegalStateException());

        assertThat(service.ask("随便问问"))
                .as("返回给调用方的文本没法自查，至少得说清是哪种异常")
                .contains("查询失败: IllegalStateException")
                .doesNotContain("null");
    }

    @Test
    @DisplayName("空问题直接拒：不能让它在 catch 里变成 200 + \"查询失败\"")
    void blankQuestionIsRejected() {
        assertThatThrownBy(() -> service.ask(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("问题不能为空");
        assertThatThrownBy(() -> service.ask("   "))
                .hasMessageContaining("问题不能为空");
        assertThatThrownBy(() -> service.askWithContext("", "c-1"))
                .hasMessageContaining("问题不能为空");
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    @DisplayName("超长问题只在日志里截断，不影响提问本身")
    void longQuestionIsAbbreviatedOnlyForLogging() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        String question = "请结合知识库说明" + "深度学习与传统机器学习在特征工程上的差别".repeat(3);

        assertThat(service.ask(question)).contains("未配置模型");
    }

    @Test
    @DisplayName("异常 message 只有空白时同样退回类型名")
    void blankMessageFallsBackToType() {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("   "));

        assertThat(service.ask("随便问问")).contains("查询失败: IllegalStateException");
    }

    @Test
    @DisplayName("检索抛异常时返回查询失败，不把异常抛给调用方")
    void wrapsRetrievalFailure() {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("vector store down"));

        assertThat(service.ask("随便问问")).contains("查询失败").contains("vector store down");
    }

    // ------------------------------------------------------------ 带上下文

    @Test
    @DisplayName("多轮问答把这一问一答都落库")
    void persistsBothSidesOfTheTurn() {
        withChatModel("可以退。");
        when(memoryMapper.selectByConversationId("c-1")).thenReturn(new ArrayList<>());

        service.askWithContext("能退吗", "c-1");

        ArgumentCaptor<ConversationMemory> captor = ArgumentCaptor.forClass(ConversationMemory.class);
        verify(memoryMapper, times(2)).insert(captor.capture());
        List<ConversationMemory> saved = captor.getAllValues();
        assertThat(saved).extracting(ConversationMemory::getRole).containsExactly("user", "assistant");
        assertThat(saved).extracting(ConversationMemory::getContent).containsExactly("能退吗", "可以退。");
        assertThat(saved).allSatisfy(m -> {
            assertThat(m.getConversationId()).isEqualTo("c-1");
            assertThat(m.getCreatedAt()).isNotNull();
        });
    }

    @Test
    @DisplayName("历史超过 10 条时只带最近 10 条进提示词")
    void trimsHistoryToLastTen() {
        withChatModel("答。");
        when(memoryMapper.selectByConversationId("c-2")).thenReturn(historyOf(12));

        service.askWithContext("新问题", "c-2");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String promptText = captor.getValue().getContents();
        // 带换行匹配：否则"内容-1"会命中"内容-10"/"内容-11"的子串
        assertThat(promptText)
                .as("最早的两条（第 0、1 条）不该出现在提示词里")
                .doesNotContain("内容-0\n", "内容-1\n");
        assertThat(promptText).contains("内容-10\n", "内容-11\n");
    }

    @Test
    @DisplayName("mapper 返回不可变列表时不能炸")
    void toleratesImmutableHistoryList() {
        // MyBatis 正常返回 ArrayList，但接口没有任何约束保证这一点；
        // 一旦换成 List.of(...) 之类的实现，history.sort(...) 会抛
        // UnsupportedOperationException，而它被 catch(Exception) 吞成"查询失败: null"，
        // 表现为"有历史记录就答不出来"，从日志里几乎看不出原因。
        when(modelProvider.getIfAvailable()).thenReturn(null);
        service.initChatClient();
        when(memoryMapper.selectByConversationId("c-3")).thenReturn(
                List.of(memory("user", "上一句"), memory("assistant", "上一答")));

        assertThatCode(() -> service.askWithContext("这一句", "c-3"))
                .doesNotThrowAnyException();
        assertThat(service.askWithContext("这一句", "c-3")).doesNotContain("查询失败");
    }

    // ------------------------------------------------------------ 清理

    @Test
    @DisplayName("清除对话只删库，不碰向量库")
    void clearsConversationWithoutTouchingVectorStore() {
        service.clearConversation("c-4");

        verify(memoryMapper).deleteByConversationId("c-4");
        verify(vectorStore, never()).delete(any(String.class));
    }

    private static ConversationMemory memory(String role, String content) {
        ConversationMemory m = new ConversationMemory();
        m.setRole(role);
        m.setContent(content);
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }

    private static List<ConversationMemory> historyOf(int size) {
        List<ConversationMemory> list = new ArrayList<>();
        IntStream.range(0, size).forEach(i -> {
            ConversationMemory m = new ConversationMemory();
            m.setRole(i % 2 == 0 ? "user" : "assistant");
            m.setContent("内容-" + i);
            m.setCreatedAt(LocalDateTime.now().plusSeconds(i));
            list.add(m);
        });
        return list;
    }

    // ------------------------------------------------------------ 异常分支

    @Test
    @DisplayName("模型返回 null 内容：抛 IllegalStateException，由外层转成\"查询失败\"")
    void nullModelAnswerIsRejected() {
        when(modelProvider.getIfAvailable()).thenReturn(chatModel);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage((String) null)))));
        service.initChatClient();

        // ask() 内部 catch 住并拼成"查询失败: 模型返回了空内容"
        assertThat(service.ask("问题")).contains("查询失败").contains("模型返回了空内容");
    }

    @Test
    @DisplayName("带上下文时检索失败同样降级为\"查询失败\"，且不落库")
    void contextQueryFailureIsWrapped() {
        when(memoryMapper.selectByConversationId("c-9")).thenReturn(new ArrayList<>());
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("vector store down"));

        assertThat(service.askWithContext("问题", "c-9"))
                .contains("查询失败").contains("vector store down");
        org.mockito.Mockito.verify(memoryMapper, never()).insert(any(ConversationMemory.class));
    }

    @Test
    @DisplayName("历史记录为 null 时不 NPE，按无历史处理")
    void nullHistoryIsTreatedAsEmpty() {
        withChatModel("收到。");
        when(memoryMapper.selectByConversationId("c-null")).thenReturn(null);

        assertThat(service.askWithContext("问题", "c-null")).isEqualTo("收到。");
    }

    @Test
    @DisplayName("历史按 createdAt 排序后再进提示词：mapper 乱序返回时不能把对话讲反")
    void historyIsSortedBeforeBuildingPrompt() {
        withChatModel("答。");
        ConversationMemory later = memory("assistant", "后答");
        later.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0, 2));
        ConversationMemory earlier = memory("user", "先问");
        earlier.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0, 1));
        when(memoryMapper.selectByConversationId("c-order")).thenReturn(new ArrayList<>(List.of(later, earlier)));

        service.askWithContext("新问题", "c-order");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String promptText = captor.getValue().getContents();
        assertThat(promptText.indexOf("user: 先问"))
                .as("不排序时提示词里的对话顺序取决于 mapper 返回顺序，模型会把回答当问题")
                .isLessThan(promptText.indexOf("assistant: 后答"));
    }

    // ------------------------------------------------------------ 日志里的问题摘要

    @Test
    @DisplayName("日志摘要只截前 30 字：正好 30 字不加省略号，31 字才加")
    void abbreviatesQuestionForLogOnly() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        String exactly30 = "一".repeat(30);
        String exactly31 = "一".repeat(31);

        assertThat(loggedQuestionFor(exactly30))
                .as("正好 30 字不该被截，否则每次日志都少一个字还带省略号")
                .isEqualTo(exactly30)
                .doesNotEndWith("...");
        assertThat(loggedQuestionFor(exactly31))
                .isEqualTo("一".repeat(30) + "...");
    }

    /** 跑一次 ask，返回日志里打出来的"问题: xxx"摘要；空串说明摘要被换成了空值。 */
    private String loggedQuestionFor(String question) {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(RAGServiceImpl.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs =
                new ch.qos.logback.core.read.ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            service.ask(question);
        } finally {
            logger.detachAppender(logs);
        }
        return logs.list.stream()
                .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .filter(m -> m.contains("问答完成"))
                .map(m -> m.replaceAll("^.*问题: ", "").replaceAll(", 回答长度: .*$", ""))
                .findFirst()
                .orElseThrow(() -> new AssertionError("没打出问答完成日志"));
    }
}
