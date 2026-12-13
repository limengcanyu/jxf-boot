package org.asura.common.util;

import com.fasterxml.uuid.Generators;

import java.time.Instant;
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
     * 生成 UUID v7（基于当前毫秒时间戳，有序）
     * 格式：36 字符（含连字符），例如：018e9a6b-1c3d-7e8f-90ab-cdef01234567
     */
    public static UUID generate() {
        // timeBasedEpochGenerator 专门用于生成 UUID v7
        return Generators.timeBasedEpochGenerator().generate();
    }

    /**
     * 生成 UUID v7 的字符串形式
     */
    public static String generateString() {
        return generate().toString();
    }

    /**
     * 从 UUID v7 中解析生成时间（毫秒级时间戳，UTC）
     * @param uuid 必须是 UUID v7，否则解析结果无效
     */
    public static long parseTimestamp(UUID uuid) {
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
     * 验证 UUID 是否为 v7 版本
     * UUID 版本通过高位第 6 个字节的前 4 位标识（v7 对应 0111）
     */
    public static boolean isVersion7(UUID uuid) {
        long version = (uuid.getMostSignificantBits() >>> 12) & 0x0F;
        return version == 7;
    }

    /**
     * 验证 UUID 字符串格式是否合法且为 v7 版本
     */
    public static boolean isValidV7String(String uuidStr) {
        try {
            UUID uuid = UUID.fromString(uuidStr);
            return isVersion7(uuid);
        } catch (IllegalArgumentException e) {
            return false; // 格式错误
        }
    }
}
