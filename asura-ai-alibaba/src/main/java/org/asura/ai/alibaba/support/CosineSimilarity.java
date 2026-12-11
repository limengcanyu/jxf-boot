package org.asura.ai.alibaba.support;

import java.util.List;

/**
 * 余弦相似度。
 *
 * <p>两个向量都必须是 L2 归一化过的（{@link TextVectorizer} 保证这一点），
 * 所以这里只需要点积。仍然做了长度与零向量的防御，避免空文本进来时算出 NaN
 * 把排序搞乱（{@code Double.NaN} 参与比较的结果是不确定的）。
 */
public final class CosineSimilarity {

    private CosineSimilarity() {
    }

    public static double of(List<Double> left, List<Double> right) {
        if (left == null || right == null || left.size() != right.size() || left.isEmpty()) {
            return 0.0;
        }

        double dot = 0.0;
        double leftNorm = 0.0;
        double rightNorm = 0.0;
        for (int i = 0; i < left.size(); i++) {
            double a = left.get(i);
            double b = right.get(i);
            dot += a * b;
            leftNorm += a * a;
            rightNorm += b * b;
        }
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm));
    }
}