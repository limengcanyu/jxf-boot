package org.asura.common.util;

import com.fasterxml.uuid.Generators;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link UuidV7Utils} 的纯单元测试：版本位、时间戳往返、字符串校验。 */
class UuidV7UtilsTest {

    @Test
    void generatesVersion7Uuid() {
        UUID uuid = UuidV7Utils.generate();
        assertNotNull(uuid);
        assertEquals(7, uuid.version(), "UUID v7 的版本位必须是 7");
        assertTrue(UuidV7Utils.isVersion7(uuid));
    }

    @Test
    void embeddedTimestampRoundTripsWithinOneSecond() {
        long before = System.currentTimeMillis();
        UUID uuid = UuidV7Utils.generate();
        long after = System.currentTimeMillis();

        long parsed = UuidV7Utils.parseTimestamp(uuid);
        assertTrue(parsed >= before && parsed <= after,
                "UUID v7 内嵌的毫秒时间戳应落在生成前后的时间窗内，实际 " + parsed);
    }

    @Test
    void stringFormIsValidAndParsesBackToSameInstant() {
        String id = UuidV7Utils.generateString();
        assertTrue(UuidV7Utils.isValidV7String(id));

        Instant instant = UuidV7Utils.parseInstant(UUID.fromString(id));
        assertEquals(UuidV7Utils.parseTimestamp(UUID.fromString(id)), instant.toEpochMilli());
    }

    @Test
    void embeddedTimestampsAreNonDecreasing() {
        // UUID v7 保证的是"按毫秒有序"，同一毫秒内的 rand_a 是随机的，
        // 所以只能断言时间戳不倒退，不能断言字符串严格递增
        UUID first = UuidV7Utils.generate();
        UUID second = UuidV7Utils.generate();
        assertTrue(UuidV7Utils.parseTimestamp(second) >= UuidV7Utils.parseTimestamp(first),
                "后生成的 UUID v7 时间戳不应倒退");
    }

    @Test
    void rejectsNonV7Strings() {
        assertFalse(UuidV7Utils.isValidV7String("not-a-uuid"));
        // v4 的随机 UUID 版本位是 4，不应被当成 v7
        assertFalse(UuidV7Utils.isValidV7String(UUID.randomUUID().toString()));
    }

    @Test
    @DisplayName("同一毫秒内连续生成也必须单调递增——否则按 id 排序就是乱的")
    void consecutiveIdsAreMonotonic() {
        // 生成器必须全进程复用：TimeBasedEpochGenerator 靠内部 _lastTimestamp/_lastEntropy
        // 保证同毫秒内递增，每次 new 一个就把序号退回随机（实测 2000 次里 1010 次倒序）。
        // 循环体里不做任何耗时操作，保证绝大部分都落在同一毫秒，才测得到这条路径。
        Set<String> seen = new HashSet<>();
        String previous = null;
        for (int i = 0; i < 2000; i++) {
            String current = UuidV7Utils.generateString();
            assertTrue(seen.add(current), "第 " + i + " 个 UUID 与前面的重复了：" + current);
            if (previous != null) {
                assertTrue(current.compareTo(previous) > 0,
                        "UUID v7 字符串必须严格递增，但 " + previous + " 之后出现了 " + current);
            }
            previous = current;
        }
    }

    @Test
    @DisplayName("校验器对 null 返回 false，不把空指针漏给调用方")
    void isValidV7StringRejectsNull() {
        assertFalse(UuidV7Utils.isValidV7String(null));
    }

    @Test
    @DisplayName("UUID.fromString 很宽松：短横线随便放都能解析，校验器不能跟着宽容")
    void isValidV7StringRejectsLenientForms() {
        // JDK 的 UUID.fromString 接受 "1-1-1-1-1" 这种横线乱放的写法：
        // "0-0-7000-8000-0" 解析出来是 00000000-0000-7000-8000-000000000000，版本位恰好是 7。
        // 只靠 fromString + 版本位判断，这个 17 字符的串会被判成"合法的 v7 UUID"——
        // 存进 varchar(36) 的是它，发给别的服务是另一个值，按它查库永远查不到。
        assertFalse(UuidV7Utils.isValidV7String("0-0-7000-8000-0"), "横线错位、长度不足的不是 UUID 串");
        assertFalse(UuidV7Utils.isValidV7String("0000000-0000-7000-8000-00000000000"), "少一位也不行");
        // 大小写仍然都收：UUID 本身不区分大小写，只要求是规范形式（36 字符、8-4-4-4-12）
        assertTrue(UuidV7Utils.isValidV7String("018E9A6B-1C3D-7E8F-90AB-CDEF01234567"));
    }

    @Test
    @DisplayName("非 v7 的 UUID 解析时间戳必须报错，而不是返回一个假时间")
    void parseTimestampRejectsNonV7() {
        // v4 的随机 UUID：前 48 位是随机数，右移出来约合公元 8885 年
        UUID v4 = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> UuidV7Utils.parseTimestamp(v4));
        assertThrows(IllegalArgumentException.class, () -> UuidV7Utils.parseInstant(v4));

        // v1（时间型但不是 v7）同样不是 48 位毫秒时间戳
        UUID v1 = Generators.timeBasedGenerator().generate();
        assertEquals(1, v1.version());
        assertThrows(IllegalArgumentException.class, () -> UuidV7Utils.parseTimestamp(v1));
    }

    @Test
    @DisplayName("isVersion7 收 null 抛带字段名的空指针，不用 JDK 内部那句信息")
    void isVersion7RejectsNullWithClearMessage() {
        NullPointerException ex = assertThrows(NullPointerException.class, () -> UuidV7Utils.isVersion7(null));
        assertEquals("uuid", ex.getMessage());
    }
}
