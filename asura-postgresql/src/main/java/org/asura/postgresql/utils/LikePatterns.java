package org.asura.postgresql.utils;

/**
 * LIKE 模糊查询的入参转义。
 *
 * <p>用户输入 {@code %} 时，如果不转义，SQL 里的 {@code like '%' || ? || '%'} 会变成 {@code like '%%%'}，
 * 匹配整张表；输入 {@code _} 则匹配任意一个字符。两种情况都不会报错，只会静默返回错误的结果集——
 * 搜索框里打一个百分号就把全表捞出来，既慢又像数据泄露。</p>
 *
 * <p>转义后必须配合 SQL 里的 {@code escape '\'} 使用，否则反斜杠只是普通字符，等于没转义。</p>
 */
public final class LikePatterns {

    /** 与 SQL 里 {@code escape '\'} 声明的转义符保持一致 */
    public static final char ESCAPE = '\\';

    private LikePatterns() {
    }

    /**
     * 转义 LIKE 的元字符：{@code \} → {@code \\}、{@code %} → {@code \%}、{@code _} → {@code \_}。
     *
     * <p>反斜杠必须第一个替换，否则会把后面刚加上的转义反斜杠再转一次。</p>
     *
     * @param value 原始用户输入，null 原样返回
     * @return 可直接放进 {@code like ... escape '\'} 的模式串
     */
    public static String escape(String value) {
        if (value == null) {
            return null;
        }
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}