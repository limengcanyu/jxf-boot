package org.asura.ai.alibaba.dto.response;

/**
 * 健康信息。
 *
 * @param status      UP / DOWN
 * @param service     服务名
 * @param version     版本
 * @param dashscope   CONFIGURED / MISSING，区分"没配 Key"和"Key 不对"
 * @param memoryStore 对话记忆的存储介质：REDIS / MEMORY
 * @param vectorStore 向量文档的存储介质：REDIS / MEMORY
 */
public record HealthResponse(
        String status,
        String service,
        String version,
        String dashscope,
        String memoryStore,
        String vectorStore) {
}
