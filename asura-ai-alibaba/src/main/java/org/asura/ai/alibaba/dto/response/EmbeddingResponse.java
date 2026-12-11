package org.asura.ai.alibaba.dto.response;

import java.util.List;

/**
 * 向量生成响应。
 *
 * @param embeddings 每段文本一个向量，已 L2 归一化
 * @param model      生成方式标识
 * @param dimension  向量维度
 */
public record EmbeddingResponse(List<List<Double>> embeddings, String model, int dimension) {
}
