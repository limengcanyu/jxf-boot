package org.asura.ai.alibaba.entity;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 一条对话记录。
 *
 * @param conversationId 会话 ID
 * @param role           角色，{@code user} 或 {@code assistant}
 * @param content        内容
 * @param createdAt      写入时间，对外固定输出 {@code yyyy-MM-dd HH:mm:ss}
 */
public record ConversationMemory(
        String conversationId,
        String role,
        String content,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {

    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";
}