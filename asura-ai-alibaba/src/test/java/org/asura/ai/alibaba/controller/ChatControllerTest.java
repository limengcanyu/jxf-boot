package org.asura.ai.alibaba.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.service.ChatService;
import org.asura.ai.alibaba.service.MemoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 对话接口的四个入口。
 *
 * <p>关键是最后两个参数必须一致：{@code chatWithMemory(request, conversationId, true)}——
 * 第三个参数是 {@code true} 才会把本轮问答写进记忆，写成 {@code false} 时接口照样 200，
 * 但下一轮对话完全没有上下文，这种"静默失效"只能靠断言参数发现。</p>
 */
class ChatControllerTest {

    private final ChatService chatService = mock(ChatService.class);
    private final MemoryService memoryService = mock(MemoryService.class);
    private final ChatController controller = new ChatController(chatService, memoryService);

    private static ChatResponse answer(String conversationId) {
        return new ChatResponse("回答", "qwen-max", 12L, conversationId);
    }

    @Test
    @DisplayName("POST /api/ai/chat：交给 chat()，会话 ID 由服务端决定")
    void chatDelegates() {
        when(chatService.chat(any(ChatRequest.class))).thenReturn(answer("generated"));

        ChatResponse response = controller.chat(new ChatRequest("你好", null, null, null, null));

        assertThat(response.conversationId()).isEqualTo("generated");
        assertThat(response.content()).isEqualTo("回答");
    }

    @Test
    @DisplayName("POST /memory/{id}：路径上的会话 ID 生效，且要求写入记忆")
    void chatWithMemorySavesMemory() {
        when(chatService.chatWithMemory(any(ChatRequest.class), eq("c1"), anyBoolean())).thenReturn(answer("c1"));

        ChatResponse response = controller.chatWithMemory("c1", new ChatRequest("你好", null, null, null, null));

        // 返回值必须原样透出去：只 verify 调用参数会漏掉"算完就 return null"这种写法
        assertThat(response).isNotNull();
        assertThat(response.content()).isEqualTo("回答");
        assertThat(response.conversationId()).isEqualTo("c1");
        verify(chatService).chatWithMemory(any(ChatRequest.class), eq("c1"), eq(true));
    }

    @Test
    @DisplayName("GET /memory/{id}：把 query 参数组装成 ChatRequest，对话 ID 同时写进请求体")
    void chatWithMemoryGetBuildsRequest() {
        when(chatService.chatWithMemory(any(ChatRequest.class), eq("c2"), anyBoolean())).thenReturn(answer("c2"));

        ChatResponse response = controller.chatWithMemoryGet("c2", "在吗");

        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatService).chatWithMemory(captor.capture(), eq("c2"), eq(true));
        assertThat(captor.getValue().message()).isEqualTo("在吗");
        // ChatRequest 的紧凑构造器会补默认 model，这里顺带证明 GET 入口也走同一套默认值
        assertThat(captor.getValue().model()).isEqualTo(ChatRequest.DEFAULT_MODEL);
        assertThat(captor.getValue().conversationId()).isEqualTo("c2");
        assertThat(response.conversationId()).isEqualTo("c2");
    }

    @Test
    @DisplayName("DELETE /memory/{id}：返回是否真的删掉了记录")
    void clearMemoryReportsExistence() {
        when(memoryService.delete("c3")).thenReturn(true);

        assertThat(controller.clearMemory("c3")).isTrue();
        assertThat(controller.clearMemory("c4")).isFalse();
    }
}