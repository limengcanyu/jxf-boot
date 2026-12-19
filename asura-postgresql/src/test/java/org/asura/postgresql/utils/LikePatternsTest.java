package org.asura.postgresql.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * LIKE 入参转义。
 *
 * <p>这些用例的价值不在"字符串被替换了"，而在"搜索框输入一个百分号不会把全表捞出来"——
 * 转义少了任何一个字符，SQL 都照常执行、照常返回错误的结果，没有任何报错。
 */
class LikePatternsTest {

    @Test
    @DisplayName("普通文本原样返回，不做多余改动")
    void leavesPlainTextUntouched() {
        assertThat(LikePatterns.escape("阿里")).isEqualTo("阿里");
        assertThat(LikePatterns.escape("Acme Inc.")).isEqualTo("Acme Inc.");
    }

    @Test
    @DisplayName("百分号被转义：搜「%」不会变成匹配全表")
    void escapesPercent() {
        assertThat(LikePatterns.escape("100%")).isEqualTo("100\\%");
        assertThat(LikePatterns.escape("%")).isEqualTo("\\%");
    }

    @Test
    @DisplayName("下划线被转义：否则「_」会匹配任意单字符")
    void escapesUnderscore() {
        assertThat(LikePatterns.escape("a_b")).isEqualTo("a\\_b");
    }

    @Test
    @DisplayName("反斜杠先被转义：否则后面新加的转义符会被二次转义")
    void escapesBackslashBeforeOthers() {
        // "a\%" 里的反斜杠必须先变成两个，再处理 %，结果才是「字面量反斜杠 + 字面量百分号」
        assertThat(LikePatterns.escape("a\\%")).isEqualTo("a\\\\\\%");
    }

    @Test
    @DisplayName("null 原样返回：调用方用它表示「不过滤」")
    void nullPassesThrough() {
        assertThat(LikePatterns.escape(null)).isNull();
    }
}