package org.asura.jackson.consts;

import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

/**
 * 日期时间格式常量。
 *
 * <p>Jackson 2 的 {@code ObjectMapper} 与 HTTP 层的 {@code spring.jackson.date-format} 共用这三个格式，
 * 保证两条链路对 {@link java.util.Date} 的输出一致。
 *
 * <p>注意"展示格式"与"解析格式"不是一回事：常量里写的是 {@code yyyy}（year-of-era，SimpleDateFormat 只认它），
 * 真正用来解析的 formatter 必须由 {@link #strict(String)} 生成——年份换成 {@code uuuu} 并切到
 * {@link ResolverStyle#STRICT}，否则 {@code 2026-02-31} 会被静默夹成 {@code 2026-02-28}。
 */
public final class DateTimeConstants {

    /** 默认日期时间格式 */
    public static final String DEFAULT_DATE_TIME_FORMAT = "yyyy-MM-dd HH:mm:ss";

    /** 默认日期格式 */
    public static final String DEFAULT_DATE_FORMAT = "yyyy-MM-dd";

    /** 默认时间格式 */
    public static final String DEFAULT_TIME_FORMAT = "HH:mm:ss";

    /** 默认时区：报文里的 {@code Date} 一律按北京时间解释 */
    public static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";

    private DateTimeConstants() {
    }

    /**
     * 由展示格式生成**严格**解析用的 formatter。
     *
     * <p>两处都不能省：
     * <ul>
     *   <li>{@code yyyy} → {@code uuuu}：{@code yyyy} 是 year-of-era，STRICT 模式下不给 era 就报
     *       "Unable to obtain LocalDate"；{@code uuuu} 是 proleptic year，没这个问题。</li>
     *   <li>{@link ResolverStyle#STRICT}：默认的 SMART 会把越界日期"就近修正"，
     *       {@code 2026-02-31} 变 {@code 2026-02-28}、{@code 24:00:00} 变 {@code 00:00}，
     *       调用方填错的日子会安静地变成另一天，查都查不出来。</li>
     * </ul>
     *
     * <p>常量本身不能直接改成 {@code uuuu}：{@code spring.jackson.date-format} 走 {@code SimpleDateFormat}，
     * 它不认 {@code uuuu}，启动就会抛 {@code IllegalArgumentException}。
     */
    public static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern.replace('y', 'u')).withResolverStyle(ResolverStyle.STRICT);
    }
}