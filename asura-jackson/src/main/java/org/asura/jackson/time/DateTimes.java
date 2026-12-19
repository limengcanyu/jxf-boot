package org.asura.jackson.time;

import org.asura.jackson.consts.DateTimeConstants;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

/**
 * {@link Date} 与报文里那段"北京时间文本"之间的转换，两条 JSON 链路共用。
 *
 * <p>为什么不用 {@code SimpleDateFormat}：
 * <ul>
 *   <li>它默认 <b>lenient</b>，{@code 2026-02-31 10:30:00} 会被滚成 {@code 2026-03-03 10:30:00}，
 *       {@code 25:61:61} 会变成次日 {@code 02:02:01}——都是 200，数据全错。</li>
 *   <li>它不是线程安全的，而 Jackson 的序列化器是全局单例。</li>
 * </ul>
 * 换成 {@link DateTimeFormatter}（不可变、线程安全）+ 严格解析，两个问题一起没了。
 */
public final class DateTimes {

    /** 报文里的 Date 按北京时间解释 */
    private static final ZoneId ZONE = ZoneId.of(DateTimeConstants.DEFAULT_TIME_ZONE);

    private static final DateTimeFormatter FORMATTER =
            DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT);

    private DateTimes() {
    }

    /** {@code Date} → {@code 2026-12-07 10:30:00} */
    public static String format(Date date) {
        return FORMATTER.format(date.toInstant().atZone(ZONE));
    }

    /**
     * {@code 2026-12-07 10:30:00} → {@code Date}，按北京时间定位。
     *
     * @throws java.time.format.DateTimeParseException 格式不对或日期不存在（如 2 月 31 日）
     */
    public static Date parse(String text) {
        return Date.from(LocalDateTime.parse(text, FORMATTER).atZone(ZONE).toInstant());
    }
}