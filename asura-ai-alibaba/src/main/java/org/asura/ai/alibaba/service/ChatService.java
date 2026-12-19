package org.asura.ai.alibaba.service;

import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;

/**
 * 对话。
 */
public interface ChatService {

    /**
     * 一次性对话：服务端新建会话。响应里会带回 {@code conversationId}。
     *
     * @param request 请求
     * @return 响应
     */
    ChatResponse chat(ChatRequest request);

    /**
     * 带记忆的对话。
     *
     * <p>原来这个方法只存在于实现类上，controller 靠 {@code (ChatServiceImpl) chatService}
     * 强转来调——接口白定义了。提到接口之后强转没有了。
     *
     * @param request        请求
     * @param conversationId 会话 ID
     * @param saveMemory     是否把本轮问答写入记忆
     * @return 响应
     */
    ChatResponse chatWithMemory(ChatRequest request, String conversationId, boolean saveMemory);
}
