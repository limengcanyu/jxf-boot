package org.asura.auto.configuration.other;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 示例 Bean 本身：问候语拼接、空名兜底、属性不可为 null。
 */
class OtherGreeterTest {

    @Test
    @DisplayName("properties() 原样返回构造时拿到的属性对象")
    void exposesProperties() {
        OtherProperties properties = new OtherProperties("Hey");

        assertThat(new OtherGreeter(properties).properties()).isSameAs(properties);
    }

    @Test
    @DisplayName("属性为 null 时构造即失败，不留一个半残的 Bean")
    void rejectsNullProperties() {
        assertThatThrownBy(() -> new OtherGreeter(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("properties");
    }

    @Test
    @DisplayName("名字前后空格被去掉，空串与全空白都退回 world")
    void stripsNameAndFallsBackToWorld() {
        OtherGreeter greeter = new OtherGreeter(new OtherProperties("Hello"));

        assertThat(greeter.greet(" asura ")).isEqualTo("Hello, asura");
        assertThat(greeter.greet("")).isEqualTo("Hello, world");
        assertThat(greeter.greet("   ")).isEqualTo("Hello, world");
        assertThat(greeter.greet(null)).isEqualTo("Hello, world");
    }

    @Test
    @DisplayName("全角空格也算空白：既判为空、也不会留在结果里")
    void treatsFullWidthSpaceAsBlank() {
        OtherGreeter greeter = new OtherGreeter(new OtherProperties("Hello"));
        String fullWidth = "\u3000";

        // 纯全角空格：isBlank 认为是空白，直接回退 world
        assertThat(greeter.greet(fullWidth)).isEqualTo("Hello, world");
        // 前后夹着全角空格：trim 去不掉 U+3000，strip 才能去掉
        assertThat(greeter.greet(fullWidth + "asura" + fullWidth)).isEqualTo("Hello, asura");
    }
}