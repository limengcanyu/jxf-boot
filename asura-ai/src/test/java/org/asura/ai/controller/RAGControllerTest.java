package org.asura.ai.controller;

import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.RAGService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RAG 问答接口的 Web 层切片测试。
 *
 * <p>与 {@code DocumentControllerTest} 同样的两处处理：mock 掉 {@code JwtTokenProvider}
 * （{@code JwtAuthenticationFilter} 作为 {@code Filter} 会被切片捞进容器），
 * 并用 {@code addFilters = false} 跳过安全过滤链。
 */
@WebMvcTest(RAGController.class)
@AutoConfigureMockMvc(addFilters = false)
class RAGControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RAGService ragService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void askWithoutConversationIdReturnsAnswerOnly() throws Exception {
        when(ragService.ask("Hello")).thenReturn("Hello! This is a test response.");

        mockMvc.perform(post("/api/rag/ask")
                        .contentType("application/json")
                        .content("{\"question\":\"Hello\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Hello! This is a test response."))
                .andExpect(jsonPath("$.conversationId").doesNotExist());
    }

    @Test
    void askWithConversationIdRoutesToContextualAsk() throws Exception {
        when(ragService.askWithContext("Hello", "test-conversation")).thenReturn("Hello with context!");

        mockMvc.perform(post("/api/rag/ask")
                        .contentType("application/json")
                        .content("{\"question\":\"Hello\",\"conversationId\":\"test-conversation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Hello with context!"))
                .andExpect(jsonPath("$.conversationId").value("test-conversation"));
    }

    @Test
    void emptyConversationIdFallsBackToStatelessAsk() throws Exception {
        when(ragService.ask("Hello")).thenReturn("stateless");

        mockMvc.perform(post("/api/rag/ask")
                        .contentType("application/json")
                        .content("{\"question\":\"Hello\",\"conversationId\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("stateless"))
                .andExpect(jsonPath("$.conversationId").doesNotExist());
    }

    @Test
    void clearConversationReturns204AndDelegates() throws Exception {
        mockMvc.perform(delete("/api/rag/conversation/test-conversation"))
                .andExpect(status().isNoContent());

        verify(ragService).clearConversation("test-conversation");
    }
}