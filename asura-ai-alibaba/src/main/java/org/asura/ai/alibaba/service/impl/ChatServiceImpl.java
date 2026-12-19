package org.asura.ai.alibaba.service.impl;

import java.util.List;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.entity.ConversationMemory;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.ChatService;
import org.asura.ai.alibaba.service.MemoryService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * 对话实现。
 *
 * <p>两个关键改动：
 * <ul>
 *   <li>{@code ChatClient} 延迟获取。原来注入 {@code ChatClient.Builder} 每次请求都
 *       {@code build()} 一个新实例，而且没有 Key 时整个应用起不来；</li>
 *   <li>响应里回填 {@code conversationId} 与 {@code totalTokens}。原来 builder 少写一个字段，
 *       客户端拿到 {@code conversationId=null}，续聊根本无从下手。</li>
 * </ul>
 */
@Slf4j
@Service
public class ChatServiceImpl implements ChatService {

    private static final int HISTORY_LIMIT = 10;

    private static final String SYSTEM_PROMPT = """
            你是 asura-boot 演示项目里的对话助手。回答要简洁，用中文。
            下面是本会话已有的对话，请据此理解上下文；没有历史时按新会话处理。
            """;

    private final ObjectProvider<ChatClient.Builder> clientBuilderProvider;
    private final ObjectProvider<ChatModel> chatModelProvider;
    private final MemoryService memoryService;

    public ChatServiceImpl(ObjectProvider<ChatClient.Builder> clientBuilderProvider,
                           ObjectProvider<ChatModel> chatModelProvider,
                           MemoryService memoryService) {
        this.clientBuilderProvider = clientBuilderProvider;
        this.chatModelProvider = chatModelProvider;
        this.memoryService = memoryService;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        String conversationId = (request.conversationId() == null || request.conversationId().isBlank())
                ? UUID.randomUUID().toString()
                : request.conversationId();
        return chatWithMemory(request, conversationId, true);
    }

    @Override
    public ChatResponse chatWithMemory(ChatRequest request, String conversationId, boolean saveMemory) {
        ChatClient client = requireClient();
        String history = formatHistory(memoryService.getHistory(conversationId, HISTORY_LIMIT));

        // 请求里声明的 model / temperature / maxTokens 必须真的下发给模型。
        // 原来只把它们回显进响应，实际调用永远走默认模型、默认温度、默认输出上限——
        // 调用方以为换了 qwen-turbo，账单和效果都还是 qwen-max。
        // Spring AI 2.x 的 options() 收的是 Builder（1.x 收的是已 build 的 ChatOptions），
        // 传错类型编译期就会报"推论变量上限不兼容"
        ChatOptions.Builder<?> options = ChatOptions.builder()
                .model(request.model())
                .temperature(request.temperature())
                .maxTokens(request.maxTokens());
        var modelResponse = client.prompt()
                .options(options)
                .system(SYSTEM_PROMPT + "\n对话历史：\n" + (history.isEmpty() ? "（无）" : history))
                .user(request.message())
                .call()
                .chatResponse();

        String content = modelResponse.getResult() == null || modelResponse.getResult().getOutput() == null
                ? ""
                : modelResponse.getResult().getOutput().getText();
        Long totalTokens = null;
        if (modelResponse.getMetadata() != null && modelResponse.getMetadata().getUsage() != null) {
            Integer value = modelResponse.getMetadata().getUsage().getTotalTokens();
            totalTokens = value == null ? null : value.longValue();
        }

        if (saveMemory) {
            memoryService.save(conversationId, ConversationMemory.ROLE_USER, request.message());
            memoryService.save(conversationId, ConversationMemory.ROLE_ASSISTANT, content);
        }

        log.debug("对话完成 - conversationId={}, model={}, tokens={}", conversationId, request.model(), totalTokens);
        return new ChatResponse(content, request.model(), totalTokens, conversationId);
    }

    /**
     * 取 ChatClient。
     *
     * <p>{@code ObjectProvider.getIfAvailable()} 在 bean 定义存在但创建失败时<b>会抛异常</b>，
     * 不是返回 null——空 Key 场景下 {@code chatClientBuilder} 就是因为缺 {@code ChatModel}
     * 创建失败，直接把 503 变成 500。所以这里必须连取 bean 的动作一起包住。
     */
    private ChatClient requireClient() {
        try {
            ChatClient.Builder builder = clientBuilderProvider.getIfAvailable();
            if (builder != null) {
                return builder.build();
            }
        } catch (Exception e) {
            log.debug("ChatClient.Builder 不可用: {}", e.getMessage());
        }
        try {
            ChatModel chatModel = chatModelProvider.getIfAvailable();
            if (chatModel != null) {
                return ChatClient.create(chatModel);
            }
        } catch (Exception e) {
            log.debug("ChatModel 不可用: {}", e.getMessage());
        }
        throw BusinessException.unavailable("未配置 AI_DASHSCOPE_API_KEY，模型接口不可用");
    }

    private String formatHistory(List<ConversationMemory> history) {
        if (history.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (ConversationMemory memory : history) {
            builder.append(memory.role()).append(": ").append(memory.content()).append('\n');
        }
        return builder.toString();
    }
}
