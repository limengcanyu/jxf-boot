package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.MemoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;

class ChatServiceImplTest {

    @Test
    @DisplayName("没有 ChatModel 时返回 503，而不是让应用起不来")
    void returns503WithoutModel() {
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatClient.Builder> builderProvider = mock(ObjectProvider.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatModel> modelProvider = mock(ObjectProvider.class);
        MemoryService memoryService = mock(MemoryService.class);

        ChatServiceImpl service = new ChatServiceImpl(builderProvider, modelProvider, memoryService);
        ChatRequest request = new ChatRequest("你好", null, null, null, null);

        assertThatThrownBy(() -> service.chat(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> org.assertj.core.api.Assertions
                        .assertThat(((BusinessException) ex).getCode()).isEqualTo(503))
                .hasMessageContaining("AI_DASHSCOPE_API_KEY");
    }
}
