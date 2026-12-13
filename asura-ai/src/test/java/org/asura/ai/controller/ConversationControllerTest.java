package org.asura.ai.controller;

import org.asura.ai.entity.ConversationMemory;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.ConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 会话接口的 Web 层切片，关掉过滤链。
 *
 * <p>路径里有两个 DELETE 共用一个前缀：{@code /api/conversations} 清空、{@code /{id}} 删单个。
 * 路由配错时清空会变成删某一个，所以这里两条都单独跑一遍。
 */
@WebMvcTest(ConversationController.class)
@AutoConfigureMockMvc(addFilters = false)
class ConversationControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ConversationService conversationService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void createReturnsConversationId() throws Exception {
        when(conversationService.createConversation()).thenReturn("conv-9");

        mvc.perform(post("/api/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value("conv-9"));
    }

    @Test
    void listReturnsIds() throws Exception {
        when(conversationService.listConversations()).thenReturn(List.of("conv-1", "conv-2"));

        mvc.perform(get("/api/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0]").value("conv-1"));
    }

    @Test
    void historyReturnsMessages() throws Exception {
        ConversationMemory m = new ConversationMemory();
        m.setId("m-1");
        m.setConversationId("conv-1");
        m.setRole("user");
        m.setContent("你好");
        when(conversationService.getConversationHistory("conv-1")).thenReturn(List.of(m));

        mvc.perform(get("/api/conversations/conv-1/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("user"))
                .andExpect(jsonPath("$[0].content").value("你好"));
    }

    @Test
    void summaryReturnsMap() throws Exception {
        when(conversationService.getConversationSummary("conv-1"))
                .thenReturn(Map.of("messageCount", 3, "conversationId", "conv-1"));

        mvc.perform(get("/api/conversations/conv-1/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messageCount").value(3));
    }

    @Test
    void deleteOneReturns204() throws Exception {
        mvc.perform(delete("/api/conversations/conv-1"))
                .andExpect(status().isNoContent());

        verify(conversationService).deleteConversation("conv-1");
    }

    @Test
    void deleteAllReturns204() throws Exception {
        mvc.perform(delete("/api/conversations"))
                .andExpect(status().isNoContent());

        verify(conversationService).deleteAllConversations();
    }
}