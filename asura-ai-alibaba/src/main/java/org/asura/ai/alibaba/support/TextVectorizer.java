package org.asura.ai.alibaba.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 文本 → 定长稠密向量的本地实现。
 *
 * <p>不调模型：中文按单字 + 相邻二字组切，英文数字按连续字母数字切，每个 token 用
 * {@code hashCode} 落到固定桶，并按哈希高位决定加减，最后做 L2 归一化。
 *
 * <p>为什么不用 {@code Math.random()}：原来的实现每个向量都是随机数，两段毫不相干的文本
 * 余弦值也在 0 附近抖动，于是"相似度搜索"实际是"取前 K 条"。用哈希向量之后，
 * 共享词多的文本余弦值明显更高，检索才成立。
 *
 * <p>它的局限要写清楚：这是词袋哈希，不懂语义。"北京"和"首都"不相似，"猫"和"猫咪"只靠
 * 单字"猫"相似。接 DashScope 的 EmbeddingModel 才能真正解决，但那需要 API Key，
 * 模块要在无 Key 环境里也能演示检索流程，所以保留这一层作为默认实现。
 */
public final class TextVectorizer {

    private static final int CJK_START = 0x4E00;
    private static final int CJK_END = 0x9FFF;

    private TextVectorizer() {
    }

    public static List<Double> vectorize(String text, int dimension) {
        double[] vector = new double[dimension];
        List<String> tokens = tokenize(text);
        for (String token : tokens) {
            int hash = token.hashCode();
            int index = Math.floorMod(hash, dimension);
            double sign = ((hash >>> 16) & 1) == 0 ? 1.0 : -1.0;
            vector[index] += sign;
        }

        double norm = 0.0;
        for (double value : vector) {
            norm += value * value;
        }
        List<Double> result = new ArrayList<>(dimension);
        if (norm == 0.0) {
            for (int i = 0; i < dimension; i++) {
                result.add(0.0);
            }
            return result;
        }
        double scale = 1.0 / Math.sqrt(norm);
        for (double value : vector) {
            result.add(value * scale);
        }
        return result;
    }

    static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }

        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                int j = i;
                while (j < text.length() && isCjk(text.charAt(j))) {
                    j++;
                }
                String run = text.substring(i, j);
                for (int k = 0; k < run.length(); k++) {
                    tokens.add(String.valueOf(run.charAt(k)));
                    if (k + 1 < run.length()) {
                        tokens.add(run.substring(k, k + 2));
                    }
                }
                i = j;
            } else if (Character.isLetterOrDigit(c)) {
                int j = i;
                while (j < text.length() && !isCjk(text.charAt(j)) && Character.isLetterOrDigit(text.charAt(j))) {
                    j++;
                }
                tokens.add(text.substring(i, j).toLowerCase(Locale.ROOT));
                i = j;
            } else {
                i++;
            }
        }
        return tokens;
    }

    private static boolean isCjk(char c) {
        return c >= CJK_START && c <= CJK_END;
    }
}