package org.asura.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void parseRejectsUlidThatIsValidAlphabetButIllegalValue() {
        // 26 个字符都在字母表里、长度也对，但 I 是被 Crockford 排除的字符。
        // Ulid.from 不会抛，原来 parse 直接给出公元 3120 年——校验器和解析器两套口径
        String bad = "IIIIIIIIIIIIIIIIIIIIIIIIII";
        assertFalse(UlidGenerator.isValid(bad));

        assertThrows(IllegalArgumentException.class, () -> UlidGenerator.parse(bad));
        assertThrows(IllegalArgumentException.class, () -> UlidGenerator.parseInstant(bad));
        assertThrows(IllegalArgumentException.class, () -> UlidGenerator.parse(bad, ZoneId.of("UTC")));
    }

    @Test
    void parseRejectsNullInsteadOfJdkMessage() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.parse(null));
        assertTrue(e.getMessage().contains("ULID"), "消息要说明是 ULID 不合法，而不是 JDK 的 Invalid ULID: \"null\"");
        assertThrows(IllegalArgumentException.class, () -> UlidGenerator.parseInstant(null));
    }

    @Test
    void parseRejectsOverflowingFirstChar() {
        assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.parse("8ZZZZZZZZZZZZZZZZZZZZZZZZZ"),
                "8 开头的 26 位是 128 位溢出，isValid 已判非法，parse 必须一致");
    }

    @Test
    void generateExplainsOutOfRangeTime() {
        // ULID 的时间戳只有 48 位，1970 之前与 10890 年之后都放不下。
        // ulid-creator 原话是 Invalid time value，看不出是哪个值越界、也不知道边界在哪
        IllegalArgumentException before = assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.generate(LocalDateTime.of(1800, 1, 1, 0, 0), ZoneId.of("UTC")));
        assertTrue(before.getMessage().contains("10889"), "消息要给出上界");
        assertTrue(before.getMessage().contains("1800"), "消息要带上越界的实际时间");
        assertTrue(before.getCause() instanceof IllegalArgumentException, "原始异常要保留");

        IllegalArgumentException after = assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.generate(LocalDateTime.of(12000, 1, 1, 0, 0), ZoneId.of("UTC")));
        assertTrue(after.getMessage().contains("12000"));
    }

    @Test
    void generateRejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> UlidGenerator.generate(null, ZoneId.of("UTC")));
        assertThrows(NullPointerException.class,
                () -> UlidGenerator.generate(LocalDateTime.of(2024, 1, 1, 0, 0), null));
        assertThrows(NullPointerException.class, () -> UlidGenerator.parse(UlidGenerator.generate(), null));
    }

    @Test
    void stillParsesAfterValidationAdded() {
        // 加了校验之后合法输入的往返不能变
        LocalDateTime time = LocalDateTime.of(2024, 6, 1, 12, 30, 15);
        String ulid = UlidGenerator.generate(time);

        assertEquals(time, UlidGenerator.parse(ulid));
        assertEquals(UlidGenerator.parse(ulid).atZone(UlidGenerator.DEFAULT_ZONE).toInstant(),
                UlidGenerator.parseInstant(ulid));
    }

    @Test
    @DisplayName("parse 遇到非法输入要抛，而且消息里看得出是哪个值——包括 null")
    void parseRejectsIllegalInputWithReadableMessage() {
        // 变异测试（PIT）在这里抓到：把异常消息里的 `ulid == null ? "null" : ulid` 取反，
        // 所有测试仍然全绿——因为根本没有一条测试进过 requireValid 的抛错分支。
        // 那个分支是这个类唯一的防线：Ulid.from("IIII...") 不抛异常、会解析出公元 3120 年，
        // 脏数据就这样"看起来很正常"地流到下游。
        IllegalArgumentException malformed = assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.parse("IIIIIIIIIIIIIIIIIIIIIIIIII"));
        assertTrue(malformed.getMessage().contains("不是合法的 ULID"), malformed.getMessage());
        assertTrue(malformed.getMessage().contains("IIII"), "消息要带上出问题的值：" + malformed.getMessage());

        IllegalArgumentException nullCase = assertThrows(IllegalArgumentException.class,
                () -> UlidGenerator.parse((String) null));
        assertTrue(nullCase.getMessage().contains("null"), "null 输入要显示成 null，不能变成空串：" + nullCase.getMessage());

        // parseInstant 走同一个校验，别在另一个入口上漏掉
        assertThrows(IllegalArgumentException.class, () -> UlidGenerator.parseInstant("too-short"));
    }
}
