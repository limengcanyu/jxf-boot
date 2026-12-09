package org.asura.ai.config;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内存版 VectorStore 的检索行为。
 *
 * <p>这个实现是"关键词打分"而不是向量相似度，所以测试重点不是精确排序，
 * 而是三条容易被写坏的性质：中文能命中、不相关的不返回、删除真的删掉。
 */
class KeywordVectorStoreTest {

    private final VectorStore store = new VectorStoreConfig().keywordVectorStore();

    private static Document doc(String id, String text) {
        return new Document(id, text, Map.of("source", "test"));
    }

    @Test
    void chineseQueryMatchesWithoutSpaces() {
        store.add(List.of(
                doc("1", "机器学习是AI的核心技术之一，包括监督学习和强化学习。"),
                doc("2", "容器化技术可以简化应用部署和管理。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("机器学习").topK(5).build());

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).getId()).isEqualTo("1");
    }

    @Test
    void unrelatedQueryReturnsEmptyInsteadOfTopK() {
        store.add(List.of(doc("1", "产品设计原则包括用户中心设计。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("量子计算").topK(5).build());

        assertThat(hits).isEmpty();
    }

    @Test
    void wholeSentenceHitOutranksPartialBigramHit() {
        store.add(List.of(
                doc("exact", "本白皮书介绍微服务架构的拆分原则。"),
                doc("partial", "架构这个词经常被滥用，微服务只是其中一种。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("微服务架构").topK(2).build());

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).getId()).isEqualTo("exact");
    }

    @Test
    void deleteRemovesFromIndex() {
        store.add(List.of(doc("1", "待删除的文档内容")));
        store.delete(List.of("1"));

        assertThat(store.similaritySearch(SearchRequest.builder().query("待删除").topK(5).build())).isEmpty();
    }

    @Test
    void emptyStoreReturnsEmptyList() {
        assertThat(store.similaritySearch(SearchRequest.builder().query("任意").topK(5).build())).isEmpty();
    }
}
