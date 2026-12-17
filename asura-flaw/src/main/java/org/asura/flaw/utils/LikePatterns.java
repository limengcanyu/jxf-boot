package org.asura.flaw.utils;

/**
 * LIKE 参数的转义——{@link SQLInjectionUtils} 的正面版本。
 *
 * <p>跟"把 % 删掉"的区别在于：{@code %}、{@code _} 是 LIKE 的业务语义，必须保留给 SQL，
 * 所以要转义的是**用户输入里**的同名符号，而不是把它们从查询里摘掉。
 * 配套的 SQL 必须显式写 {@code ESCAPE '\'}，见 {@code ExampleTableMapper.xml}。
 */
public final class LikePatterns {

    private LikePatterns() {
    }

    /**
     * 转义 LIKE 的通配符，让用户输入的 {@code %}、{@code _} 只当作普通字符参与匹配。
     *
     * @param value 用户输入，null 原样返回（null 交给 SQL 处理成 NULL，不在这里编造空串）
     */
    public static String escape(String value) {
        if (value == null) {
            return null;
        }
        // 反斜杠必须先换，否则会把后面新加的转义符再转一次
        return value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
