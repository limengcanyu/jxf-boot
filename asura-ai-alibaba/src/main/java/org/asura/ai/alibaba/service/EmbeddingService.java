package org.asura.ai.alibaba.service;

import java.util.List;

import org.asura.ai.alibaba.dto.request.EmbeddingRequest;
import org.asura.ai.alibaba.dto.response.EmbeddingResponse;
import org.asura.ai.alibaba.entity.VectorMatch;

/**
 * 向量能力：生成、入库、检索。
 */
public interface EmbeddingService {

    /**
     * 生成向量。默认用本地哈希向量，不依赖外部服务。
     *
     * @param request 请求
     * @return 向量结果
     */
    EmbeddingResponse generateEmbeddings(EmbeddingRequest request);

    /**
     * 写入向量库。
     *
     * @param texts     文本
     * @param namespace 命名空间
     * @return 写入条数
     */
    int storeEmbeddings(List<String> texts, String namespace);

    /**
     * 检索。
     *
     * @param query     查询文本
     * @param topK      条数
     * @param namespace 命名空间
     * @return 命中列表
     */
    List<VectorMatch> searchEmbeddings(String query, int topK, String namespace);
}
