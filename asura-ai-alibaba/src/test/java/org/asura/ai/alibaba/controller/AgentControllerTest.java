package org.asura.ai.alibaba.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.service.AgentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 代理接口的委派与回填。
 *
 * <p>三个入口各自把 {@code conversationId}、{@code model} 原样带回响应——
 * 这条以前断过：builder 少写一个字段，客户端拿到 {@code conversationId=null}，续聊无从下手。</p>
 */
class AgentControllerTest {

    private final AgentService agentService = mock(AgentService.class);
    private final AgentController controller = new AgentController(agentService);

    @Test
    @DisplayName("POST /chat：透传消息与会话 ID，model 取请求里的值")
    void chatDelegates() {
        when(agentService.chat("你好", "c1")).thenReturn("回答");

        ChatResponse response = controller.chat(new ChatRequest("你好", "qwen-plus", null, null, "c1"));

        assertThat(response.content()).isEqualTo("回答");
        assertThat(response.model()).isEqualTo("qwen-plus");
        assertThat(response.conversationId()).isEqualTo("c1");
        assertThat(response.totalTokens()).isNull();
    }

    @Test
    @DisplayName("POST /chat/tools：走带工具路由的方法，不是普通 chat")
    void chatWithToolsDelegates() {
        when(agentService.chatWithTools("帮我计算 1+1", "c2")).thenReturn("1+1 = 2");

        ChatResponse response = controller.chatWithTools(new ChatRequest("帮我计算 1+1", null, null, null, "c2"));

        assertThat(response.content()).isEqualTo("1+1 = 2");
        assertThat(response.model()).isEqualTo(ChatRequest.DEFAULT_MODEL);
        assertThat(response.conversationId()).isEqualTo("c2");
    }

    @Test
    @DisplayName("没带会话 ID 时服务端生成并回填，客户端才能续聊")
    void generatesConversationIdWhenMissing() {
        when(agentService.chat(eq("你好"), anyString())).thenReturn("回答");

        ChatResponse response = controller.chat(new ChatRequest("你好", null, null, null, null));
        ChatResponse toolResponse = controller.chatWithTools(new ChatRequest("你好", null, null, null, "  "));

        assertThat(response.conversationId()).isNotBlank();
        assertThat(toolResponse.conversationId()).isNotBlank();
        assertThat(response.conversationId()).isNotEqualTo(toolResponse.conversationId());
        // 生成出来的 ID 必须真的传给服务层，否则历史还是记在空会话上
        verify(agentService).chat("你好", response.conversationId());
    }

    @Test
    @DisplayName("GET /chat/{conversationId}：浏览器直接试的入口，model 用默认值")
    void chatGetUsesDefaultModel() {
        when(agentService.chat("在吗", "c3")).thenReturn("在");

        ChatResponse response = controller.chatGet("c3", "在吗");

        assertThat(response.content()).isEqualTo("在");
        assertThat(response.model()).isEqualTo(ChatRequest.DEFAULT_MODEL);
        assertThat(response.conversationId()).isEqualTo("c3");
    }
}