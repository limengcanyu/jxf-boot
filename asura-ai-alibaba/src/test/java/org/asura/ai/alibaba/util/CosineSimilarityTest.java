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
    @DisplayName("模长不为 1 的向量也按点积除以模长之积算，结果为 24/25")
    void handlesNonUnitLengthVectors() {
        // 归一化向量的模长恒为 1，除法和乘法结果一样，所以只有非单位长度的输入
        // 才能验出"分母是两个模长相乘"：3,4 与 4,3 的点积 24、两个模长都是 5，
        // 24 / (5 * 5) = 0.96。分母写成 5 / 5 会得 24，写成 5 * 5 之外的乘除换位也对不上。
        assertThat(CosineSimilarity.of(List.of(3.0, 4.0), List.of(4.0, 3.0))).isEqualTo(24.0 / 25.0);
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