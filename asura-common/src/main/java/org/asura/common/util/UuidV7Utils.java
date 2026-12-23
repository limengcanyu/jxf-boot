package org.asura.common.util;

import com.fasterxml.uuid.Generators;
import com.fasterxml.uuid.impl.TimeBasedEpochGenerator;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * UUID v7 工具：48 位毫秒时间戳 + 版本位 + 随机位，生成即有序，适合做数据库主键。
 *
 * <p>原类里带一个 {@code main} 演示方法，用 {@code System.out} 打印示例值；
 * 现在由 {@code UuidV7UtilsTest} 覆盖同样的场景，演示代码删掉。
 */
public final class UuidV7Utils {

    private UuidV7Utils() {
        // 工具类，禁止实例化
    }

    /**
     * 全进程共用这一个生成器。
     *
     * <p>{@code TimeBasedEpochGenerator} 内部持有 {@code _lastTimestamp} + {@code _lastEntropy} 和一把锁，
     * 靠它们保证同一个毫秒内的多个 UUID 单调递增（不是随机）。每次调用都 {@code Generators.timeBasedEpochGenerator()}
     * 新建一个实例，这两项状态每次归零，同一毫秒内的序号退回随机——实测 2000 次连续生成有 1010 次相邻倒序，
     * "生成即有序"就名存实亡了。生成器本身是线程安全的（内部加锁），静态复用没有并发问题。
     * </p>
     */
    private static final TimeBasedEpochGenerator GENERATOR = Generators.timeBasedEpochGenerator();

    /**
     * 生成 UUID v7（基于当前毫秒时间戳，有序）
     * 格式：36 字符（含连字符），例如：018e9a6b-1c3d-7e8f-90ab-cdef01234567
     */
    public static UUID generate() {
        // timeBasedEpochGenerator 专门用于生成 UUID v7；必须复用上面的静态实例，见字段注释
        return GENERATOR.generate();
    }

    /**
     * 生成 UUID v7 的字符串形式
     */
    public static String generateString() {
        return generate().toString();
    }

    /**
     * 从 UUID v7 中解析生成时间（毫秒级时间戳，UTC）
     *
     * <p>非 v7 的 UUID 前 48 位不是时间戳，直接右移会得到一个看起来合理、实际毫无意义的数字
     * （v4 实测解析出 218215636768815，约合公元 8885 年），静默传给下游就是脏数据。所以这里显式校验版本，
     * 不符合的立刻抛 {@link IllegalArgumentException}。</p>
     *
     * @param uuid UUID，必须为 v7 版本
     * @return 生成时刻的毫秒时间戳（UTC）
     * @throws IllegalArgumentException 传入的不是 v7
     */
    public static long parseTimestamp(UUID uuid) {
        if (!isVersion7(uuid)) {
            throw new IllegalArgumentException("不是 UUID v7，无法解析时间戳：" + uuid);
        }
        // UUID v7 前 48 位为毫秒时间戳（自 1970-01-01 UTC 起）
        // 高位（mostSignificantBits）共 64 位，前 48 位为时间戳，需右移 16 位提取
        long timestampBits = (uuid.getMostSignificantBits() >>> 16) & 0x0000FFFFFFFFFFFFL;
        return timestampBits;
    }

    /**
     * 从 UUID v7 中解析生成时间（Instant 类型，UTC）
     */
    public static Instant parseInstant(UUID uuid) {
        return Instant.ofEpochMilli(parseTimestamp(uuid));
    }

    /**
     * 验证 UUID 是否为 v7 版本。
     * UUID 版本通过高位第 6 个字节的前 4 位标识（v7 对应 0111）。
     *
     * <p>入参是已经解析好的 {@code UUID}，传 {@code null} 属于调用方写错，直接抛带字段名的空指针，
     * 不用 JDK 内部那句看不出所以然的信息。校验**外部字符串**的入口是
     * {@link #isValidV7String(String)}，那个对 {@code null} 返回 {@code false}。</p>
     */
    public static boolean isVersion7(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        long version = (uuid.getMostSignificantBits() >>> 12) & 0x0F;
        return version == 7;
    }

    /**
     * 验证 UUID 字符串格式是否合法且为 v7 版本。
     *
     * <p>{@code null} 返回 {@code false} 而不是抛异常：这是校验外部输入的入口，
     * "没传"和"传错了"对调用方的处理方式是一样的，跟 {@code UlidGenerator.isValid(null)} 保持一致。
     * 原来的实现只 catch {@link IllegalArgumentException}，而 {@code UUID.fromString(null)}
     * 抛的是 {@code NullPointerException}（{@code Cannot invoke "String.length()" because "name" is null}），
     * 直接从校验器里漏出去。</p>
     *
     * <p><b>还要求是规范形式（36 字符、8-4-4-4-12）。</b> {@code UUID.fromString} 比名字看起来宽松得多：
     * 它接受 {@code "1-1-1-1-1"} 这种横线乱放、每组位数不足的写法，
     * {@code "0-0-7000-8000-0"} 会解析成 {@code 00000000-0000-7000-8000-000000000000}——版本位恰好是 7。
     * 只比版本位，这个 17 字符的串就会被判成"合法的 v7 UUID"：存进 {@code varchar(36)} 的是它、
     * 发给别的服务是另一个值、按它查库永远查不到。所以解析后再让它 {@code toString()} 往返一次，
     * 和入参（忽略大小写）对不上就说明不是规范形式。</p>
     */
    public static boolean isValidV7String(String uuidStr) {
        if (uuidStr == null) {
            return false;
        }
        try {
            UUID uuid = UUID.fromString(uuidStr);
            return uuid.toString().equalsIgnoreCase(uuidStr) && isVersion7(uuid);
        } catch (IllegalArgumentException e) {
            return false; // 格式错误
        }
    }
}
