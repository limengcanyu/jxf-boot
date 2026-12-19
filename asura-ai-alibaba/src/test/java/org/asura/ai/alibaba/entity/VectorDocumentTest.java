package org.asura.ai.alibaba.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 向量文档的构建入口。
 *
 * <p>{@code metadata} 用 {@code Map.of()} 而不是 null：Redis 里存的是 JSON，
 * 反序列化回来时 {@code null} 与 {@code {}} 的语义不同，统一成空 map 可以少一个分支。</p>
 */
class VectorDocumentTest {

    @Test
    @DisplayName("of() 补空 metadata，id 与向量原样保留")
    void ofFillsEmptyMetadata() {
        VectorDocument document = VectorDocument.of("id-1", "北京天气", List.of(0.6, 0.8));

        assertThat(document.id()).isEqualTo("id-1");
        assertThat(document.content()).isEqualTo("北京天气");
        assertThat(document.vector()).containsExactly(0.6, 0.8);
        assertThat(document.metadata()).isEmpty();
    }

    @Test
    @DisplayName("命中记录带 id、原文与相似度")
    void matchCarriesScore() {
        VectorMatch match = new VectorMatch("id-1", "北京天气", 0.92);

        assertThat(match.id()).isEqualTo("id-1");
        assertThat(match.content()).isEqualTo("北京天气");
        assertThat(match.score()).isEqualTo(0.92);
    }

    @Test
    @DisplayName("metadata 可放任意附加信息，并被原样带走")
    void keepsMetadata() {
        VectorDocument document = new VectorDocument("id-2", "文本", List.of(1.0), Map.of("source", "test"));

        assertThat(document.metadata()).containsEntry("source", "test");
    }
}