package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.entity.ConversationMemory;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.MemoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 对话服务：模型不可用时的降级、历史拼接、token 回填。
 *
 * <p>ChatClient 的链式调用很长（{@code prompt().system().user().call().chatResponse()}），
 * 全部用 mock 逐段接起来。这么做的价值在于把"没有 API Key 时到底发生什么"钉死：
 * 必须是 503，而不是启动失败或 500。</p>
 */
class ChatServiceImplTest {

    private ChatClient client;
    private ChatClient.ChatClientRequestSpec requestSpec;
    private ChatClient.CallResponseSpec callSpec;
    private ChatClient.Builder builder;
    private ObjectProvider<ChatClient.Builder> builderProvider;
    private ObjectProvider<ChatModel> modelProvider;
    private MemoryService memoryService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        client = mock(ChatClient.class);
        requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        callSpec = mock(ChatClient.CallResponseSpec.class);
        builder = mock(ChatClient.Builder.class);
        builderProvider = mock(ObjectProvider.class);
        modelProvider = mock(ObjectProvider.class);
        memoryService = mock(MemoryService.class);

        when(builder.build()).thenReturn(client);
        when(client.prompt()).thenReturn(requestSpec);
        when(requestSpec.options(any())).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(builderProvider.getIfAvailable()).thenReturn(builder);
        when(memoryService.getHistory(anyString(), anyInt())).thenReturn(List.of());
    }

    private ChatServiceImpl service() {
        return new ChatServiceImpl(builderProvider, modelProvider, memoryService);
    }

    private static org.springframework.ai.chat.model.ChatResponse response(String text, Integer totalTokens) {
        ChatResponseMetadata metadata = mock(ChatResponseMetadata.class);
        when(metadata.getUsage()).thenReturn(totalTokens == null ? null : new DefaultUsage(10, 20, totalTokens));
        return new org.springframework.ai.chat.model.ChatResponse(
                List.of(new Generation(new AssistantMessage(text))), metadata);
    }

    private static ChatRequest request() {
        return new ChatRequest("你好", null, null, null, null);
    }

    @Test
    @DisplayName("请求里的 model / temperature / maxTokens 真的下发给模型")
    void passesRequestedOptionsToModel() {
        when(memoryService.getHistory("c1", 10)).thenReturn(List.of());
        // 先算出来再打桩：response(...) 内部自己会 when(...)，写在 thenReturn 里会 UnfinishedStubbing
        var modelResponse = response("好的", 7);
        when(callSpec.chatResponse()).thenReturn(modelResponse);

        service().chat(new ChatRequest("你好", "qwen-turbo", 0.2, 128, "c1"));

        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<ChatOptions.Builder> options = ArgumentCaptor.forClass(ChatOptions.Builder.class);
        verify(requestSpec).options(options.capture());
        // 只回显不下发的话，调用方以为换了模型/限制了输出，实际还是默认值
        ChatOptions passed = options.getValue().build();
        assertThat(passed.getModel()).isEqualTo("qwen-turbo");
        assertThat(passed.getTemperature()).isEqualTo(0.2);
        assertThat(passed.getMaxTokens()).isEqualTo(128);
    }

    @Test
    @DisplayName("没有 ChatModel 时返回 503，而不是让应用起不来")
    void returns503WithoutModel() {
        when(builderProvider.getIfAvailable()).thenReturn(null);
        when(modelProvider.getIfAvailable()).thenReturn(null);

        assertThatThrownBy(() -> service().chat(request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(503))
                .hasMessageContaining("AI_DASHSCOPE_API_KEY");
    }

    @Test
    @DisplayName("正常对话：内容与 totalTokens 回填，用户与助手两条消息都进记忆")
    void savesBothSidesOfConversation() {
        org.springframework.ai.chat.model.ChatResponse modelAnswer = response("模型的回答", 42);
        when(callSpec.chatResponse()).thenReturn(modelAnswer);

        ChatResponse result = service().chatWithMemory(request(), "c1", true);

        assertThat(result.content()).isEqualTo("模型的回答");
        assertThat(result.totalTokens()).isEqualTo(42L);
        assertThat(result.conversationId()).isEqualTo("c1");
        assertThat(result.model()).isEqualTo(ChatRequest.DEFAULT_MODEL);

        ArgumentCaptor<String> role = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(memoryService, times(2)).save(eq("c1"), role.capture(), content.capture());
        assertThat(role.getAllValues()).containsExactly(ConversationMemory.ROLE_USER,
                ConversationMemory.ROLE_ASSISTANT);
        assertThat(content.getAllValues()).containsExactly("你好", "模型的回答");
    }

    @Test
    @DisplayName("历史会拼进 system prompt；saveMemory=false 时不写记忆")
    void putsHistoryIntoSystemPrompt() {
        when(memoryService.getHistory("c1", 10)).thenReturn(List.of(
                new ConversationMemory("c1", "user", "上一句", LocalDateTime.now()),
                new ConversationMemory("c1", "assistant", "上一答", LocalDateTime.now())));
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", 1);
        when(callSpec.chatResponse()).thenReturn(answer);

        service().chatWithMemory(request(), "c1", false);

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).system(system.capture());
        assertThat(system.getValue()).contains("user: 上一句").contains("assistant: 上一答");
        verify(memoryService, never()).save(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("无历史时 prompt 里明确写「（无）」，避免模型以为被截断")
    void marksEmptyHistory() {
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", 1);
        when(callSpec.chatResponse()).thenReturn(answer);

        service().chatWithMemory(request(), "c1", false);

        ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).system(system.capture());
        assertThat(system.getValue()).contains("（无）");
    }

    @Test
    @DisplayName("模型没返回 usage 时 totalTokens 是 null，不是 0")
    void leavesTokensNullWhenUsageMissing() {
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", null);
        when(callSpec.chatResponse()).thenReturn(answer);

        assertThat(service().chatWithMemory(request(), "c1", false).totalTokens()).isNull();
    }

    @Test
    @DisplayName("模型返回空结果时内容为空串，不抛 NPE")
    void toleratesEmptyResult() {
        org.springframework.ai.chat.model.ChatResponse empty =
                mock(org.springframework.ai.chat.model.ChatResponse.class);
        when(empty.getResult()).thenReturn(null);
        when(callSpec.chatResponse()).thenReturn(empty);

        assertThat(service().chatWithMemory(request(), "c1", false).content()).isEmpty();
    }

    @Test
    @DisplayName("chat 不传 conversationId 时服务端生成 UUID 并用它存记忆")
    void generatesConversationIdWhenAbsent() {
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", 1);
        when(callSpec.chatResponse()).thenReturn(answer);

        ChatResponse result = service().chat(request());

        assertThat(result.conversationId()).isNotBlank().hasSize(36);
        ArgumentCaptor<String> id = ArgumentCaptor.forClass(String.class);
        verify(memoryService, times(2)).save(id.capture(), anyString(), anyString());
        assertThat(id.getAllValues()).containsOnly(result.conversationId());
    }

    @Test
    @DisplayName("chat 传入 conversationId 时沿用，便于续聊")
    void keepsProvidedConversationId() {
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", 1);
        when(callSpec.chatResponse()).thenReturn(answer);

        ChatResponse result = service().chat(new ChatRequest("继续", null, null, null, "keep-me"));

        assertThat(result.conversationId()).isEqualTo("keep-me");
    }

    @Test
    @DisplayName("拿 Builder 时抛异常（bean 创建失败）→ 回落 ChatModel，仍能对话")
    void fallsBackToChatModelWhenBuilderFails() {
        when(builderProvider.getIfAvailable()).thenThrow(new IllegalStateException("builder 创建失败"));
        ChatModel chatModel = mock(ChatModel.class);
        when(modelProvider.getIfAvailable()).thenReturn(chatModel);
        org.springframework.ai.chat.model.ChatResponse modelAnswer = response("走 ChatModel", 7);
        when(callSpec.chatResponse()).thenReturn(modelAnswer);

        try (MockedStatic<ChatClient> stub = mockStatic(ChatClient.class)) {
            stub.when(() -> ChatClient.create(chatModel)).thenReturn(client);

            ChatResponse result = service().chatWithMemory(request(), "c1", false);

            assertThat(result.content()).isEqualTo("走 ChatModel");
            stub.verify(() -> ChatClient.create(chatModel));
        }
    }

    @Test
    @DisplayName("Builder 与 ChatModel 都创建失败 → 503（不能变成 500）")
    void returns503WhenBothProvidersFail() {
        when(builderProvider.getIfAvailable()).thenThrow(new IllegalStateException("builder boom"));
        when(modelProvider.getIfAvailable()).thenThrow(new IllegalStateException("model boom"));

        assertThatThrownBy(() -> service().chat(request()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(503));
    }

    @Test
    @DisplayName("conversationId 只有空白字符时同样生成 UUID")
    void blankConversationIdGeneratesUuid() {
        // response() 内部会 stub metadata，必须先落局部变量再 thenReturn，否则 UnfinishedStubbing
        org.springframework.ai.chat.model.ChatResponse answer = response("好的", 1);
        when(callSpec.chatResponse()).thenReturn(answer);

        ChatResponse result = service().chat(new ChatRequest("继续", null, null, null, "   "));

        assertThat(result.conversationId()).isNotBlank().hasSize(36);
    }

    @Test
    @DisplayName("模型回了 Generation 但 output 为 null 时内容为空串")
    void toleratesNullOutput() {
        org.springframework.ai.chat.model.ChatResponse answer = new org.springframework.ai.chat.model.ChatResponse(
                List.of(new Generation(null)), mock(ChatResponseMetadata.class));
        when(callSpec.chatResponse()).thenReturn(answer);

        assertThat(service().chatWithMemory(request(), "c1", false).content()).isEmpty();
    }

    @Test
    @DisplayName("usage 存在但没有 totalTokens 时回 null，而不是 0")
    void leavesTokensNullWhenUsageHasNoTotal() {
        org.springframework.ai.chat.metadata.Usage usage = mock(org.springframework.ai.chat.metadata.Usage.class);
        when(usage.getTotalTokens()).thenReturn(null);
        ChatResponseMetadata metadata = mock(ChatResponseMetadata.class);
        when(metadata.getUsage()).thenReturn(usage);
        when(callSpec.chatResponse()).thenReturn(new org.springframework.ai.chat.model.ChatResponse(
                List.of(new Generation(new AssistantMessage("好的"))), metadata));

        assertThat(service().chatWithMemory(request(), "c1", false).totalTokens()).isNull();
    }
}
