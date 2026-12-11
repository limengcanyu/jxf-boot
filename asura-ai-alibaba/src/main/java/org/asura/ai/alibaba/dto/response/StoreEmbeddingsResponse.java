package org.asura.ai.alibaba.dto.response;

/**
 * 写入向量库的结果。
 *
 * @param count     写入条数
 * @param namespace 命名空间
 */
public record StoreEmbeddingsResponse(int count, String namespace) {
}
