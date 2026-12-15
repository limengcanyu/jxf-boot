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
        OtherProperties properties = new OtherProperties(false, "Hey");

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
    void trimsNameAndFallsBackToWorld() {
        OtherGreeter greeter = new OtherGreeter(new OtherProperties(true, "Hello"));

        assertThat(greeter.greet(" asura ")).isEqualTo("Hello, asura");
        assertThat(greeter.greet("")).isEqualTo("Hello, world");
        assertThat(greeter.greet("   ")).isEqualTo("Hello, world");
        assertThat(greeter.greet(null)).isEqualTo("Hello, world");
    }
}