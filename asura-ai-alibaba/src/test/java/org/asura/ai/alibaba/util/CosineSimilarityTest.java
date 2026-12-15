package org.asura.ai.alibaba.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 余弦相似度的防呆分支。
 *
 * <p>这几种输入在生产里真的会出现：空文本向量是全零（"没 token"），
 * 换过向量维度之后新旧文档长度不一致。不挡的话算出 {@code NaN}，
 * 而 {@code NaN} 参与比较结果不确定，排序会莫名其妙乱掉。</p>
 */
class CosineSimilarityTest {

    @Test
    @DisplayName("完全相同的向量：相似度 1")
    void identicalVectors() {
        assertThat(CosineSimilarity.of(List.of(0.6, 0.8), List.of(0.6, 0.8))).isEqualTo(1.0);
    }

    @Test
    @DisplayName("正交向量：相似度 0")
    void orthogonalVectors() {
        assertThat(CosineSimilarity.of(List.of(1.0, 0.0), List.of(0.0, 1.0))).isZero();
    }

    @Test
    @DisplayName("空向量（空文本的产物）与长度不一致都返回 0，不返回 NaN")
    void degenerateInputsReturnZero() {
        assertThat(CosineSimilarity.of(List.of(), List.of())).isZero();
        assertThat(CosineSimilarity.of(List.of(0.0, 0.0), List.of(0.6, 0.8))).isZero();
        assertThat(CosineSimilarity.of(List.of(0.6, 0.8), List.of(0.0, 0.0))).isZero();
        assertThat(CosineSimilarity.of(List.of(1.0), List.of(1.0, 0.0))).isZero();
        assertThat(CosineSimilarity.of(null, List.of(1.0))).isZero();
        assertThat(CosineSimilarity.of(List.of(1.0), null)).isZero();
    }
}