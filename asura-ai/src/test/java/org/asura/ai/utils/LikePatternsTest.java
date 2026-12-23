package org.asura.ai.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * LIKE 通配符转义。
 *
 * <p>这几个字符不转义的后果不是报错，而是"结果悄悄变成全表"——所以每条都要钉住输出串的逐字节形状。</p>
 */
class LikePatternsTest {

    @Test
    @DisplayName("百分号与下划线转成字面量")
    void escapesWildcards() {
        assertThat(LikePatterns.escape("100%")).isEqualTo("100\\%");
        assertThat(LikePatterns.escape("a_b")).isEqualTo("a\\_b");
        assertThat(LikePatterns.escape("%_%")).isEqualTo("\\%\\_\\%");
    }

    @Test
    @DisplayName("反斜杠先转，否则后面的转义符会被再转一遍")
    void escapesBackslashFirst() {
        assertThat(LikePatterns.escape("C:\\temp")).isEqualTo("C:\\\\temp");
        // 输入本身是 "\%"：先变成 "\\%"，再给 % 加转义 → "\\\%"
        assertThat(LikePatterns.escape("\\%")).isEqualTo("\\\\\\%");
    }

    @Test
    @DisplayName("普通文本与中文原样返回，null 保持 null")
    void leavesPlainTextAlone() {
        assertThat(LikePatterns.escape("向量检索")).isEqualTo("向量检索");
        assertThat(LikePatterns.escape("rag 2.0")).isEqualTo("rag 2.0");
        assertThat(LikePatterns.escape("")).isEmpty();
        assertThat(LikePatterns.escape(null)).isNull();
    }
}