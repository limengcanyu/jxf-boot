package org.asura.ai.alibaba.support;

/**
 * 四则运算表达式求值（递归下降）。
 *
 * <p>原来的实现按 {@code + - * /} 的顺序 split 再递归，看起来"先加后乘"像是把优先级处理对了，
 * 实际上左结合是坏的：{@code 1-2-3} 被拆成 {@code 1-(2-3)} 得 2（正确是 -4），
 * {@code 8/4/2} 拆成 {@code 8/(4/2)} 得 4（正确是 1）。负号直接 {@link NumberFormatException}。
 *
 * <p>文法：
 * <pre>
 * expr   := term (('+' | '-') term)*
 * term   := unary (('*' | '/') unary)*
 * unary  := ('+' | '-') unary | primary
 * primary:= number | '(' expr ')'
 * </pre>
 *
 * <p>只支持小数的四则运算和括号，不识别 {@code ^}、百分号、函数。它是"工具调用演示"里
 * 能被验证的那一个，所以必须是真算。
 */
public final class Calculator {

    private final String source;
    private int pos;

    private Calculator(String source) {
        this.source = source;
        this.pos = 0;
    }

    /**
     * 求值。
     *
     * @param expression 表达式，如 {@code (1+2)*3}
     * @return 结果
     * @throws IllegalArgumentException 表达式非法（含空表达式、非法字符、括号不配对、除数为 0）
     */
    public static double evaluate(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("表达式为空");
        }
        Calculator calculator = new Calculator(expression);
        double value = calculator.parseExpression();
        calculator.skipSpaces();
        if (calculator.pos < calculator.source.length()) {
            throw new IllegalArgumentException("无法解析的字符: '" + calculator.source.charAt(calculator.pos) + "'");
        }
        return value;
    }

    private double parseExpression() {
        double value = parseTerm();
        while (true) {
            skipSpaces();
            if (eat('+')) {
                value += parseTerm();
            } else if (eat('-')) {
                value -= parseTerm();
            } else {
                return value;
            }
        }
    }

    private double parseTerm() {
        double value = parseUnary();
        while (true) {
            skipSpaces();
            if (eat('*')) {
                value *= parseUnary();
            } else if (eat('/')) {
                double divisor = parseUnary();
                if (divisor == 0.0) {
                    throw new IllegalArgumentException("除数为 0");
                }
                value /= divisor;
            } else {
                return value;
            }
        }
    }

    private double parseUnary() {
        skipSpaces();
        if (eat('-')) {
            return -parseUnary();
        }
        if (eat('+')) {
            return parseUnary();
        }
        return parsePrimary();
    }

    private double parsePrimary() {
        skipSpaces();
        if (eat('(')) {
            double value = parseExpression();
            skipSpaces();
            if (!eat(')')) {
                throw new IllegalArgumentException("括号不配对");
            }
            return value;
        }
        return parseNumber();
    }

    private double parseNumber() {
        skipSpaces();
        int start = pos;
        boolean seenDot = false;
        while (pos < source.length()) {
            char c = source.charAt(pos);
            if (Character.isDigit(c)) {
                pos++;
            } else if (c == '.' && !seenDot) {
                seenDot = true;
                pos++;
            } else {
                break;
            }
        }
        if (start == pos) {
            throw new IllegalArgumentException("缺少数字");
        }
        return Double.parseDouble(source.substring(start, pos));
    }

    private boolean eat(char expected) {
        if (pos < source.length() && source.charAt(pos) == expected) {
            pos++;
            return true;
        }
        return false;
    }

    private void skipSpaces() {
        while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) {
            pos++;
        }
    }
}