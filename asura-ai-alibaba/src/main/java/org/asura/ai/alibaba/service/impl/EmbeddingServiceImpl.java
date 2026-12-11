package org.asura.ai.alibaba.service.impl;

import java.util.ArrayList;
import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.request.EmbeddingRequest;
import org.asura.ai.alibaba.dto.response.EmbeddingResponse;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.EmbeddingService;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.asura.ai.alibaba.support.TextVectorizer;
import org.springframework.stereotype.Service;

/**
 * 向量能力实现。
 *
 * <p>向量由 {@link TextVectorizer} 确定性生成：同一段文本永远得到同一个向量。
 * 原来用 {@code Math.random()}，同一句话两次请求的向量完全不同，
 * 入库再检索等于随机排序。
 */
@Slf4j
@Service
public class EmbeddingServiceImpl implements EmbeddingService {

    private final VectorStoreService vectorStoreService;
    private final int dimension;

    public EmbeddingServiceImpl(VectorStoreService vectorStoreService, AiProperties properties) {
        this.vectorStoreService = vectorStoreService;
        this.dimension = properties.vector().dimension();
    }

    @Override
    public EmbeddingResponse generateEmbeddings(EmbeddingRequest request) {
        List<List<Double>> embeddings = new ArrayList<>(request.texts().size());
        for (String text : request.texts()) {
            embeddings.add(TextVectorizer.vectorize(text, dimension));
        }
        log.debug("[EMBEDDING] 生成 {} 条 {} 维向量", embeddings.size(), dimension);
        return new EmbeddingResponse(embeddings, request.model(), dimension);
    }

    @Override
    public int storeEmbeddings(List<String> texts, String namespace) {
        List<VectorDocument> documents = new ArrayList<>(texts.size());
        for (String text : texts) {
            documents.add(new VectorDocument(null, text, TextVectorizer.vectorize(text, dimension), null));
        }
        vectorStoreService.addDocuments(namespace, documents);
        log.debug("[EMBEDDING] 已写入 {} 条到 namespace={}", documents.size(), namespace);
        return documents.size();
    }

    @Override
    public List<VectorMatch> searchEmbeddings(String query, int topK, String namespace) {
        return vectorStoreService.search(namespace, query, topK);
    }
}
