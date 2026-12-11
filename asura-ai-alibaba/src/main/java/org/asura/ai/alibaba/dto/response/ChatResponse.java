package org.asura.ai.alibaba.dto.response;

/**
 * 对话响应。
 *
 * <p>去掉了永远为 {@code null} 的 {@code history}/{@code promptTokens}/{@code completionTokens}——
 * 留着只会让人以为"传参能拿到"。{@code conversationId} 一定回填，客户端要靠它续聊。
 *
 * @param content        模型输出
 * @param model          模型名
 * @param totalTokens    本次消耗 token，模型未返回时为 null
 * @param conversationId 会话 ID
 */
public record ChatResponse(String content, String model, Long totalTokens, String conversationId) {
}
