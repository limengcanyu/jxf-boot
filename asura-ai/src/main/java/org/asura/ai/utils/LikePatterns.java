package org.asura.ai.utils;

/**
 * LIKE 通配符转义。
 *
 * <p>搜索框里的 {@code %} 和 {@code _} 不是普通字符：{@code like concat('%', ?, '%')} 下，
 * 用户输入一个 {@code %} 就等于"匹配全部文档"，输入 {@code _} 等于"匹配任意单字符"。
 * 两者都不报错，只是把结果换成错的——比报错更难发现。</p>
 *
 * <p>转义符用反斜杠：MySQL 与 PostgreSQL 的 {@code LIKE} 默认 escape 都是 {@code \}，
 * SQL 里不用再写 {@code ESCAPE} 子句。反斜杠必须第一个换，否则会把后加的转义符再转一遍。</p>
 */
public final class LikePatterns {

    private LikePatterns() {
    }

    /**
     * 把用户输入里的 {@code \}、{@code %}、{@code _} 转成字面量。
     *
     * @param value 用户输入，{@code null} 原样返回
     * @return 可直接拼进 {@code LIKE} 模式串的文本（仍需由 {@code concat} 补两端的 {@code %}）
     */
    public static String escape(String value) {
        if (value == null) {
            return null;
        }
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}