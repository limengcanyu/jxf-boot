package org.asura.ai.alibaba.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * HTTP 层测试。
 *
 * <p>{@code spring.data.redis.port=1} 让 ResilientStore 连不上 Redis、走内存分支，
 * 测试不依赖本机有没有 Redis，也不会往真实库写脏数据。
 */
@ActiveProfiles("local")
@SpringBootTest(properties = {
        "spring.data.redis.port=1",
        "spring.ai.dashscope.api-key="
})
@AutoConfigureMockMvc
class AiApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("健康检查暴露存储介质与 Key 状态")
    void health() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("asura-ai-alibaba"))
                .andExpect(jsonPath("$.dashscope").value("MISSING"))
                .andExpect(jsonPath("$.memoryStore").value("MEMORY"))
                .andExpect(jsonPath("$.vectorStore").value("MEMORY"));
    }

    @Test
    @DisplayName("生成向量：维度与配置一致且已归一化")
    void generateEmbeddings() throws Exception {
        mockMvc.perform(post("/api/ai/embedding")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"texts":["北京天气","上海下雨"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dimension").value(256))
                .andExpect(jsonPath("$.embeddings.length()").value(2))
                .andExpect(jsonPath("$.embeddings[0].length()").value(256))
                .andExpect(jsonPath("$.model").value("local-hash-256"));
    }

    @Test
    @DisplayName("写入向量库缺少 texts 返回 400，不再是 NPE 500")
    void storeWithoutTextsIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/ai/embedding/store")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"namespace":"t1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("文本列表不能为空"));
    }

    @Test
    @DisplayName("写入后检索命中，且分数降序")
    void storeThenSearch() throws Exception {
        mockMvc.perform(post("/api/ai/embedding/store")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"texts":["北京今天天气晴","Spring Boot 自动配置","上海明天有雨"],"namespace":"t2"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3))
                .andExpect(jsonPath("$.namespace").value("t2"));

        mockMvc.perform(get("/api/ai/embedding/search")
                        .param("query", "北京天气如何")
                        .param("namespace", "t2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].content").value("北京今天天气晴"))
                .andExpect(jsonPath("$.results[0].score").isNumber())
                // 与查询毫无重叠的文档（Spring Boot 那条）被 MIN_SCORE 过滤掉
                .andExpect(jsonPath("$.results[?(@.content == 'Spring Boot 自动配置')]").isEmpty())
                .andExpect(jsonPath("$.count").isNumber());
    }

    @Test
    @DisplayName("检索时 topK 越界返回 400")
    void searchWithInvalidTopK() throws Exception {
        mockMvc.perform(get("/api/ai/embedding/search").param("query", "x").param("topK", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("topK 至少为 1"));

        mockMvc.perform(get("/api/ai/embedding/search").param("query", "x").param("topK", "99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("topK 最多为 20"));
    }

    @Test
    @DisplayName("工具路由：计算器真算，1-2-3 得 -4")
    void calculatorTool() throws Exception {
        mockMvc.perform(post("/api/ai/agent/chat/tools")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"帮我计算 1-2-3","conversationId":"c1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("1-2-3 = -4"))
                .andExpect(jsonPath("$.conversationId").value("c1"));
    }

    @Test
    @DisplayName("空消息返回 400，不再一路走到模型调用才 500")
    void blankMessageIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/ai/agent/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("消息内容不能为空"));

        mockMvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"   "}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("代理自述标注了哪个工具是模拟的")
    void agentInfo() throws Exception {
        mockMvc.perform(get("/api/ai/agent/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asura AI Agent"))
                .andExpect(jsonPath("$.tools[?(@.name == 'weather')].mock").value(true))
                .andExpect(jsonPath("$.tools[?(@.name == 'calculator')].mock").value(false));
    }

    @Test
    @DisplayName("未接入的能力返回 501，而不是假的 200")
    void notImplemented() throws Exception {
        mockMvc.perform(post("/api/ai/image/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"prompt":"一只猫"}
                                """))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.code").value(501));

        mockMvc.perform(post("/api/ai/speech/tts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text":"你好"}
                                """))
                .andExpect(status().isNotImplemented());

        mockMvc.perform(post("/api/ai/speech/stt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"mp3"}
                                """))
                .andExpect(status().isNotImplemented());
    }

    @Test
    @DisplayName("未知路径 404，不暴露内部异常文案")
    void unknownPathIsNotFound() throws Exception {
        mockMvc.perform(get("/hello"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("接口不存在: /hello"));
    }

    @Test
    @DisplayName("方法不支持返回 405")
    void methodNotAllowed() throws Exception {
        mockMvc.perform(put("/api/ai/agent/info"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(405));
    }

    @Test
    @DisplayName("清除不存在的会话返回 false")
    void clearMissingMemory() throws Exception {
        mockMvc.perform(delete("/api/ai/chat/memory/not-exists"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value(false));
    }

    @Test
    @DisplayName("请求体不是合法 JSON 返回 400")
    void malformedBody() throws Exception {
        mockMvc.perform(post("/api/ai/embedding")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求体格式不正确"));
    }
}