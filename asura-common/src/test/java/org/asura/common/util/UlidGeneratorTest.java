package org.asura.common.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link UlidGenerator} 的纯单元测试：长度、时区换算、时间往返。 */
class UlidGeneratorTest {

    @Test
    void generates26CharUlid() {
        String ulid = UlidGenerator.generate();
        assertEquals(26, ulid.length(), "ULID 的固定长度是 26 个 Crockford Base32 字符");
        assertTrue(UlidGenerator.isValid(ulid));
    }

    @Test
    void fixedTimeRoundTripsInDefaultZone() {
        LocalDateTime time = LocalDateTime.of(2024, 1, 1, 8, 0, 0);
        String ulid = UlidGenerator.generate(time);

        assertEquals(time, UlidGenerator.parse(ulid), "同一时区下时间应精确还原到毫秒");
    }

    @Test
    void sameInstantInDifferentZonesProducesSameUlid() {
        // 北京时间 2024-01-01 08:00 与 UTC 2024-01-01 00:00 是同一时刻
        String fromChina = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 8, 0), UlidGenerator.DEFAULT_ZONE);
        String fromUtc = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 0, 0), ZoneId.of("UTC"));

        assertEquals(fromChina.substring(0, 10), fromUtc.substring(0, 10),
                "ULID 前 10 位是时间戳，同一时刻必须一致");
    }

    @Test
    void parsesIntoRequestedZone() {
        String ulid = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 0, 0), ZoneId.of("UTC"));
        LocalDateTime newYork = UlidGenerator.parse(ulid, ZoneId.of("America/New_York"));

        // 2024-01-01 00:00 UTC = 2023-12-31 19:00 EST
        assertEquals(LocalDateTime.of(2023, 12, 31, 19, 0), newYork);
    }

    @Test
    void parseInstantReturnsUtcSameAsParse() {
        String ulid = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 8, 0), UlidGenerator.DEFAULT_ZONE);

        // 北京时间 2024-01-01 08:00 == UTC 2024-01-01 00:00
        assertEquals("2024-01-01T00:00:00Z", UlidGenerator.parseInstant(ulid).toString());
    }

    @Test
    void rejectsMalformedUlid() {
        assertFalse(UlidGenerator.isValid("too-short"));
        assertFalse(UlidGenerator.isValid("IIIIIIIIIIIIIIIIIIIIIIIIII"));
    }

    @Test
    void rejectsOverflowWhenFirstCharAbove7() {
        // 26 个字符都合法，但 ULID 是 128 位塞进 130 位 Base32，首位只能 0-7；
        // 8 开头属于溢出，ulid-creator 会抛 IllegalArgumentException，必须判成非法
        assertFalse(UlidGenerator.isValid("8ZZZZZZZZZZZZZZZZZZZZZZZZZ"));
    }

    @Test
    void acceptsLowercaseBecauseParserDoes() {
        // Crockford Base32 解码时大小写等价，Ulid.from 收小写；校验器必须跟解析器口径一致，
        // 否则别的系统吐小写 ULID 时会被判成脏数据
        String ulid = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 8, 0), UlidGenerator.DEFAULT_ZONE);
        String lower = ulid.toLowerCase();

        assertTrue(UlidGenerator.isValid(lower));
        assertEquals(UlidGenerator.parse(ulid), UlidGenerator.parse(lower), "同一 ULID 大小写解析出的时间必须一致");
        assertEquals(UlidGenerator.parseInstant(ulid), UlidGenerator.parseInstant(lower));
    }

    @Test
    void acceptsMixedCase() {
        String ulid = UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 8, 0), UlidGenerator.DEFAULT_ZONE);
        String mixed = Character.toUpperCase(ulid.charAt(0)) + ulid.substring(1).toLowerCase();

        assertTrue(UlidGenerator.isValid(mixed));
    }

    @Test
    void rejectsConfusableLettersInLowercaseToo() {
        // i / l / o / u 的大小写都不在 Crockford 字母表里，开 CASE_INSENSITIVE 不能把它们放进来
        assertFalse(UlidGenerator.isValid("01arz3ndektsv4rrffq69g5fai"));
        assertFalse(UlidGenerator.isValid("01arz3ndektsv4rrffq69g5fal"));
        assertFalse(UlidGenerator.isValid("01arz3ndektsv4rrffq69g5fao"));
        assertFalse(UlidGenerator.isValid("01arz3ndektsv4rrffq69g5fau"));
    }

    @Test
    void rejectsIllegalAlphabet() {
        // I / L / O / U 不在 Crockford 字母表里，ULID 里不会出现
        assertFalse(UlidGenerator.isValid("01ARZ3NDEKTSV4RRFFQ69G5FAI"));
        assertFalse(UlidGenerator.isValid("too-short"));
        assertFalse(UlidGenerator.isValid(null));
    }
}
