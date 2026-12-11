package org.asura.ai.alibaba.dto.request;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

/**
 * 向量生成请求。
 *
 * @param texts 待转向量的文本
 * @param model 模型名，仅作为响应回显
 */
public record EmbeddingRequest(
        @NotEmpty(message = "文本列表不能为空") List<String> texts,
        String model) {

    public static final String DEFAULT_MODEL = "local-hash-256";

    public EmbeddingRequest {
        model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model;
    }
}
