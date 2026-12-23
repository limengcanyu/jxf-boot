package org.asura.common.util;

import com.github.f4b6a3.ulid.Ulid;
import com.github.f4b6a3.ulid.UlidCreator;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * ULID生成工具类
 * 默认使用中国时区（Asia/Shanghai），同时支持指定其他时区
 *
 * <p>生成与解析两个方向对"非法时间"的处理是一致的：都抛 {@link IllegalArgumentException}，
 * 不返回一个看着像真的、实际是垃圾的值。</p>
 */
public final class UlidGenerator {

    private UlidGenerator() {
        // 工具类，禁止实例化
    }

    /**
     * 默认时区：中国时区（Asia/Shanghai，UTC+8）
     */
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 生成当前时间的ULID（使用默认时区）
     */
    public static String generate() {
        return generate(LocalDateTime.now(DEFAULT_ZONE), DEFAULT_ZONE);
    }

    /**
     * 基于指定时间生成ULID（使用默认时区）
     * @param localDateTime 基于默认时区的本地时间
     */
    public static String generate(LocalDateTime localDateTime) {
        return generate(localDateTime, DEFAULT_ZONE);
    }

    /**
     * 基于指定时间和时区生成ULID
     * @param localDateTime 本地时间（需配合时区使用）
     * @param zoneId 时区（如ZoneId.of("UTC")、ZoneId.of("America/New_York")等）
     */
    public static String generate(LocalDateTime localDateTime, ZoneId zoneId) {
        Objects.requireNonNull(localDateTime, "localDateTime");
        Objects.requireNonNull(zoneId, "zoneId");

        // 将本地时间转换为UTC时间戳（ULID要求基于UTC时间戳）
        ZonedDateTime zonedDateTime = localDateTime.atZone(zoneId);
        Instant instant = zonedDateTime.toInstant();
        long timestampMs = instant.toEpochMilli();

        try {
            return UlidCreator.getUlid(timestampMs).toString();
        } catch (IllegalArgumentException e) {
            // ulid-creator 只说 "Invalid time value"，看不出是哪个值、也不是范围问题还是格式问题
            throw new IllegalArgumentException(
                    "时间超出 ULID 可表示范围（1970-01-01 00:00 UTC 至 10889-08-02）: "
                            + localDateTime + " @ " + zoneId, e);
        }
    }

    /**
     * 解析ULID的生成时间（转换为默认时区的LocalDateTime）
     */
    public static LocalDateTime parse(String ulid) {
        return parse(ulid, DEFAULT_ZONE);
    }

    /**
     * 解析ULID的生成时间（转换为指定时区的LocalDateTime）
     */
    public static LocalDateTime parse(String ulid, ZoneId zoneId) {
        Objects.requireNonNull(zoneId, "zoneId");
        Instant instant = Instant.ofEpochMilli(requireValid(ulid).getTime());
        return LocalDateTime.ofInstant(instant, zoneId);
    }

    /**
     * Crockford Base32 字母表：去掉了 I、L、O、U 四个易混淆字符。
     *
     * <p>不区分大小写。Crockford Base32 本身就规定解码时大小写等价，{@code Ulid.from()} 也照收小写，
     * 所以只认大写的正则会造出一种很别扭的错：{@code parse(lowercase)} 能跑，{@code isValid(lowercase)}
     * 却说非法。别的系统吐小写 ULID（很多 JS 实现直接 {@code toLowerCase()}）时，调用方按 isValid
     * 校验就会把合法数据判成脏数据。</p>
     */
    private static final Pattern ULID_PATTERN = Pattern.compile("[0-9A-HJKMNP-TV-Z]{26}", Pattern.CASE_INSENSITIVE);

    /**
     * 解析 ULID 内嵌的毫秒时间戳，返回 UTC 的 {@link Instant}。
     *
     * <p>{@link #parse(String)} 返回的是本地时区的 {@code LocalDateTime}，
     * 拿去做接口返回值会和 UUID v7 的 UTC 口径对不上。
     */
    public static Instant parseInstant(String ulid) {
        return Instant.ofEpochMilli(requireValid(ulid).getTime());
    }

    /**
     * 解析前必须过这一步。
     *
     * <p>{@link Ulid#from(String)} 只保证"能按 Crockford Base32 凑出 128 位"，不保证输入是 ULID：
     * {@code Ulid.from("IIIIIIIIIIIIIIIIIIIIIIIIII")} 不抛异常，解析出来是公元 3120 年。
     * 也就是说 {@link #isValid} 判成非法的字符串，直接丢给 {@link #parse} 会得到一个
     * <b>看起来完全合理</b>的时间戳——脏数据会一路静默流到下游，比抛异常难查得多。</p>
     */
    private static Ulid requireValid(String ulid) {
        if (!isValid(ulid)) {
            throw new IllegalArgumentException("不是合法的 ULID: " + (ulid == null ? "null" : ulid));
        }
        return Ulid.from(ulid);
    }

    /**
     * 验证 ULID 格式是否合法（大小写均可）。
     *
     * <p>必须先按字母表校验：{@code Ulid.from("IIII...")} 在 ulid-creator 里不会抛异常，
     * 只靠 try/catch 会把一堆非法输入判成合法。
     */
    public static boolean isValid(String ulid) {
        if (ulid == null || !ULID_PATTERN.matcher(ulid).matches()) {
            return false;
        }
        try {
            Ulid.from(ulid);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
