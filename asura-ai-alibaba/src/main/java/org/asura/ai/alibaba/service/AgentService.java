package org.asura.ai.alibaba.service;

import org.asura.ai.alibaba.dto.response.AgentInfoResponse;

/**
 * 智能代理：在对话之外演示"工具调用"这一层。
 */
public interface AgentService {

    /**
     * 纯对话，不经过工具。
     *
     * @param message        用户消息
     * @param conversationId 会话 ID
     * @return 模型输出
     */
    String chat(String message, String conversationId);

    /**
     * 先按关键词路由到工具，命中就直接返回工具结果，没命中回落到模型。
     *
     * @param message        用户消息
     * @param conversationId 会话 ID
     * @return 工具结果或模型输出
     */
    String chatWithTools(String message, String conversationId);

    /**
     * @return 能力与工具清单，含 mock 标记
     */
    AgentInfoResponse getAgentInfo();
}
