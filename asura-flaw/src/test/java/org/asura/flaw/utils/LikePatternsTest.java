package org.asura.flaw.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LIKE 参数转义：把用户输入里的通配符变成普通字符，同时不动正常的字面量。
 *
 * <p>这是 {@link SQLInjectionUtilsTest} 的对照组——同样是"处理 %"，一个把它删掉（功能没了），
 * 一个把它转义（功能还在，但只匹配字面量）。
 */
class LikePatternsTest {

    @Test
    @DisplayName("普通值原样返回，不引入多余转义")
    void plainValueIsUntouched() {
        assertThat(LikePatterns.escape("user-001")).isEqualTo("user-001");
    }

    @Test
    @DisplayName("% 被转义，用户搜 100% 就只匹配「100%」这个字面量")
    void escapesPercent() {
        assertThat(LikePatterns.escape("100%")).isEqualTo("100\\%");
    }

    @Test
    @DisplayName("_ 被转义（下划线在 LIKE 里等于「任意一个字符」）")
    void escapesUnderscore() {
        assertThat(LikePatterns.escape("a_b")).isEqualTo("a\\_b");
    }

    @Test
    @DisplayName("反斜杠先转义，否则会把后面新加的转义符再转一遍")
    void escapesBackslashBeforeAddingItsOwn() {
        assertThat(LikePatterns.escape("a\\b")).isEqualTo("a\\\\b");
        // 反斜杠 + 通配符：两处都要转，且顺序不能反
        assertThat(LikePatterns.escape("a\\%b")).isEqualTo("a\\\\\\%b");
    }

    @Test
    @DisplayName("null 原样返回，不编造空串")
    void keepsNull() {
        assertThat(LikePatterns.escape(null)).isNull();
    }
}
