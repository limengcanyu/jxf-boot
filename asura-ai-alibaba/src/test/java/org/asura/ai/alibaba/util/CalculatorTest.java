package org.asura.ai.alibaba.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CalculatorTest {

    @Test
    @DisplayName("乘除优先于加减")
    void respectsPrecedence() {
        assertThat(Calculator.evaluate("2+3*4")).isEqualTo(14.0);
        assertThat(Calculator.evaluate("10-2*3")).isEqualTo(4.0);
    }

    @Test
    @DisplayName("同级运算左结合")
    void leftAssociative() {
        assertThat(Calculator.evaluate("1-2-3")).isEqualTo(-4.0);
        assertThat(Calculator.evaluate("8/4/2")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("支持括号")
    void supportsParentheses() {
        assertThat(Calculator.evaluate("(2+3)*4")).isEqualTo(20.0);
        assertThat(Calculator.evaluate("((1+2)*(3+4))")).isEqualTo(21.0);
    }

    @Test
    @DisplayName("支持一元负号")
    void supportsUnaryMinus() {
        assertThat(Calculator.evaluate("-5+3")).isEqualTo(-2.0);
        assertThat(Calculator.evaluate("2*-3")).isEqualTo(-6.0);
        assertThat(Calculator.evaluate("-(1+2)")).isEqualTo(-3.0);
    }

    @Test
    @DisplayName("支持小数")
    void supportsDecimals() {
        assertThat(Calculator.evaluate("1.5*2")).isEqualTo(3.0);
        assertThat(Calculator.evaluate(".5+.25")).isEqualTo(0.75);
    }

    @Test
    @DisplayName("忽略空白")
    void ignoresWhitespace() {
        assertThat(Calculator.evaluate(" 1 + 2 * 3 ")).isEqualTo(7.0);
    }

    @Test
    @DisplayName("支持一元正号：+5 与 2*+3 都按正数算")
    void supportsUnaryPlus() {
        assertThat(Calculator.evaluate("+5")).isEqualTo(5.0);
        assertThat(Calculator.evaluate("2*+3")).isEqualTo(6.0);
    }

    @Test
    @DisplayName("一元符号与运算符之间隔了空格也认：2 * - 3 得 -6")
    void unarySignAfterOperatorWithSpaces() {
        // parseUnary 里先跳空格再认符号位。少了这一步，"2 * - 3" 到 parseNumber 时
        // 光标还停在空格后面的 '-' 上，会当成"缺少数字"直接抛。
        assertThat(Calculator.evaluate("2 * - 3")).isEqualTo(-6.0);
        assertThat(Calculator.evaluate("1 - - 2")).isEqualTo(3.0);
    }

    @Test
    @DisplayName("一个小数里出现第二个小数点按非法字符处理")
    void rejectsSecondDot() {
        assertThatThrownBy(() -> Calculator.evaluate("1.2.3"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无法解析的字符");
    }

    @Test
    @DisplayName("除数为 0 抛 IllegalArgumentException")
    void rejectsDivisionByZero() {
        assertThatThrownBy(() -> Calculator.evaluate("1/0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("除数为 0");
    }

    @Test
    @DisplayName("括号不配对抛 IllegalArgumentException")
    void rejectsUnbalancedParentheses() {
        assertThatThrownBy(() -> Calculator.evaluate("(1+2"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("括号不配对");
    }

    @Test
    @DisplayName("非法字符抛 IllegalArgumentException")
    void rejectsIllegalCharacter() {
        assertThatThrownBy(() -> Calculator.evaluate("1+a"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("残缺表达式抛 IllegalArgumentException")
    void rejectsIncompleteExpression() {
        assertThatThrownBy(() -> Calculator.evaluate("1+"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Calculator.evaluate("2 3"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("空表达式抛 IllegalArgumentException")
    void rejectsBlank() {
        assertThatThrownBy(() -> Calculator.evaluate(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("表达式为空");
        assertThatThrownBy(() -> Calculator.evaluate(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
