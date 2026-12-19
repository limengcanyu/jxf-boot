package org.asura.ai.alibaba.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.asura.ai.alibaba.util.CosineSimilarity;

class TextVectorizerTest {

    private static final int DIM = 256;

    @Test
    @DisplayName("同一文本永远得到同一个向量")
    void deterministic() {
        List<Double> first = TextVectorizer.vectorize("北京今天天气怎么样", DIM);
        List<Double> second = TextVectorizer.vectorize("北京今天天气怎么样", DIM);
        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("向量维度等于传入值且已归一化")
    void normalizedWithGivenDimension() {
        List<Double> vector = TextVectorizer.vectorize("杭州西湖", DIM);
        assertThat(vector).hasSize(DIM);
        double norm = Math.sqrt(vector.stream().mapToDouble(Double::doubleValue).map(v -> v * v).sum());
        assertThat(norm).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    @DisplayName("同一文本与自身的余弦相似度为 1")
    void selfSimilarityIsOne() {
        List<Double> vector = TextVectorizer.vectorize("Spring AI 向量检索", DIM);
        assertThat(CosineSimilarity.of(vector, vector)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    @DisplayName("主题相近的文本比无关文本更相似")
    void relatedTextsScoreHigher() {
        List<Double> base = TextVectorizer.vectorize("北京今天天气怎么样", DIM);
        List<Double> related = TextVectorizer.vectorize("北京明天天气如何", DIM);
        List<Double> unrelated = TextVectorizer.vectorize("香蕉的价格是多少", DIM);

        double relatedScore = CosineSimilarity.of(base, related);
        double unrelatedScore = CosineSimilarity.of(base, unrelated);
        assertThat(relatedScore).isGreaterThan(unrelatedScore);
        assertThat(relatedScore).isGreaterThan(0.3);
    }

    @Test
    @DisplayName("空文本得到零向量，与任何向量相似度为 0")
    void blankTextGivesZeroVector() {
        List<Double> zero = TextVectorizer.vectorize("   ", DIM);
        assertThat(zero).allMatch(value -> value == 0.0);
        assertThat(CosineSimilarity.of(zero, TextVectorizer.vectorize("北京", DIM))).isZero();
    }

    @Test
    @DisplayName("中文切单字与相邻二字组")
    void tokenizesChinese() {
        assertThat(TextVectorizer.tokenize("北京天气")).containsExactly("北", "北京", "京", "京天", "天", "天气", "气");
    }

    @Test
    @DisplayName("英文数字按整词切并转小写")
    void tokenizesLatin() {
        assertThat(TextVectorizer.tokenize("Spring AI 2.1")).containsExactly("spring", "ai", "2", "1");
    }

    @Test
    @DisplayName("维度不同则向量长度不同，长度不一致时相似度为 0 而不是 NaN")
    void dimensionMismatchIsSafe() {
        assertThat(TextVectorizer.vectorize("x", 16)).hasSize(16);
        assertThat(CosineSimilarity.of(TextVectorizer.vectorize("x", 16), TextVectorizer.vectorize("x", 32))).isZero();
    }

    @Test
    @DisplayName("null 与空白文本切出空 token 列表")
    void tokenizesNothingForBlank() {
        assertThat(TextVectorizer.tokenize(null)).isEmpty();
        assertThat(TextVectorizer.tokenize("   ")).isEmpty();
    }

    @Test
    @DisplayName("英文词遇到中文边界就截断，不会把两种字符粘成一个 token")
    void latinRunStopsAtCjk() {
        assertThat(TextVectorizer.tokenize("ai北京")).containsExactly("ai", "北", "北京", "京");
    }
}
