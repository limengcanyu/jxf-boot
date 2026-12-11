package org.asura.jackson.consts;

/**
 * 日期时间格式常量。
 *
 * <p>Jackson 2 的 {@code ObjectMapper} 与 HTTP 层的 {@code spring.jackson.date-format} 共用这三个格式，
 * 保证两条链路对 {@link java.util.Date} 的输出一致。
 */
public final class DateTimeConstants {

    /** 默认日期时间格式 */
    public static final String DEFAULT_DATE_TIME_FORMAT = "yyyy-MM-dd HH:mm:ss";

    /** 默认日期格式 */
    public static final String DEFAULT_DATE_FORMAT = "yyyy-MM-dd";

    /** 默认时间格式 */
    public static final String DEFAULT_TIME_FORMAT = "HH:mm:ss";

    private DateTimeConstants() {
    }
}
