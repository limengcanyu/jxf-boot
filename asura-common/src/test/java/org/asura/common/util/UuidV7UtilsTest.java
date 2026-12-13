package org.asura.common.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
}
