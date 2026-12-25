package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.request.EmbeddingRequest;
import org.asura.ai.alibaba.dto.response.EmbeddingResponse;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 向量能力实现。
 *
 * <p>这层是"计算"和"落库"之间的粘合：向量本身由 {@code TextVectorizer} 算，
 * 但"算完有没有真的写进向量库""检索是不是转给了同一个库"只能在这里盯住——
 * 少了写入那一步，{@code storeEmbeddings} 会照样返回条数、日志也照打"已写入 N 条"。
 */
class EmbeddingServiceImplTest {

    private VectorStoreService vectorStoreService;
    private EmbeddingServiceImpl service;

    @BeforeEach
    void setUp() {
        vectorStoreService = mock(VectorStoreService.class);
        service = new EmbeddingServiceImpl(
                vectorStoreService,
                new AiProperties("test", null, new AiProperties.Vector(16)));
    }

    @Test
    @DisplayName("生成向量的条数、维度与模型名都按请求回显")
    void generateEmbeddingsEchoesRequest() {
        EmbeddingResponse response = service.generateEmbeddings(
                new EmbeddingRequest(List.of("北京", "上海"), "qwen-embedding"));

        assertThat(response.embeddings()).hasSize(2);
        assertThat(response.embeddings()).allSatisfy(vector -> assertThat(vector).hasSize(16));
        assertThat(response.model()).isEqualTo("qwen-embedding");
        assertThat(response.dimension()).isEqualTo(16);
    }

    @Test
    @DisplayName("落库时把文本、算好的向量一起交给向量库，并返回写入条数")
    void storeEmbeddingsWritesDocuments() {
        int stored = service.storeEmbeddings(List.of("第一段", "第二段"), "ks");

        assertThat(stored).isEqualTo(2);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<VectorDocument>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStoreService).addDocuments(eq("ks"), captor.capture());

        List<VectorDocument> documents = new ArrayList<>(captor.getValue());
        assertThat(documents).hasSize(2);
        assertThat(documents).extracting(VectorDocument::content).containsExactly("第一段", "第二段");
        assertThat(documents).allSatisfy(document -> assertThat(document.vector()).hasSize(16));
    }

    @Test
    @DisplayName("检索原样转给向量库：namespace、查询词、topK 都不改写")
    void searchEmbeddingsDelegates() {
        List<VectorMatch> expected = List.of(new VectorMatch("id-1", "杭州西湖门票价格", 0.9));
        when(vectorStoreService.search(anyString(), anyString(), anyInt())).thenReturn(expected);

        assertThat(service.searchEmbeddings("杭州西湖", 3, "ks")).isSameAs(expected);
        verify(vectorStoreService).search("ks", "杭州西湖", 3);
    }

    @Test
    @DisplayName("空文本列表也能处理：不写库，返回 0 条")
    void storeEmbeddingsWithEmptyList() {
        assertThat(service.storeEmbeddings(List.of(), "ks")).isZero();
        verify(vectorStoreService).addDocuments(eq("ks"), any());
    }
}