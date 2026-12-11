package org.asura.ai.alibaba.service;

import java.util.List;

import org.asura.ai.alibaba.entity.ConversationMemory;

/**
 * 对话记忆。
 *
 * <p>只做追加与读取，不提供更新——对话记录是不可变的。
 */
public interface MemoryService {

    /**
     * 追加一条消息，超出上限时丢弃最早的。
     *
     * @param conversationId 会话 ID
     * @param role           角色
     * @param content        内容
     */
    void save(String conversationId, String role, String content);

    /**
     * 读取最近若干条，按时间正序返回（最早的在前面），便于直接拼 prompt。
     *
     * @param conversationId 会话 ID
     * @param limit          最多返回条数
     * @return 消息列表，无记录时为空列表
     */
    List<ConversationMemory> getHistory(String conversationId, int limit);

    /**
     * 删除整个会话。
     *
     * @param conversationId 会话 ID
     * @return 是否真的删掉了记录
     */
    boolean delete(String conversationId);

    /**
     * @return 当前存储介质：{@code REDIS} 或 {@code MEMORY}
     */
    String storageType();
}
