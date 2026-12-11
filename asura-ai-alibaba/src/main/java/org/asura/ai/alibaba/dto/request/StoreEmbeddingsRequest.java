package org.asura.ai.alibaba.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

/**
 * 写入向量库的请求。
 *
 * <p>原来是 {@code @RequestBody Map<String, Object>} 再强转成 {@code List<String>}，
 * 少了 {@code texts} 字段直接 NPE，且 {@code namespace} 读了从来没用。
 * 现在 namespace 真的参与 key 前缀，不再是一个被忽略的参数。
 *
 * @param texts     待写入文本
 * @param namespace 命名空间，隔离不同业务的数据
 */
public record StoreEmbeddingsRequest(
        @NotEmpty(message = "文本列表不能为空") List<String> texts,
        String namespace) {

    public static final String DEFAULT_NAMESPACE = "default";

    public StoreEmbeddingsRequest {
        namespace = (namespace == null || namespace.isBlank()) ? DEFAULT_NAMESPACE : namespace;
    }
}
