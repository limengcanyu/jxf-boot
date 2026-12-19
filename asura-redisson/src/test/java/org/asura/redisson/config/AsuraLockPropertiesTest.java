package org.asura.redisson.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 锁参数默认值。
 *
 * <p>leaseTime 用秒（long）而不是 Duration，就是为了避免 -1 写成 -1 秒后被换算成 -1000ms
 * 丢掉看门狗语义——这条约束必须有测试盯着。
 */
class AsuraLockPropertiesTest {

    @Test
    @DisplayName("默认等待 3 秒、租期 -1（看门狗）、前缀 asura:lock")
    void defaults() {
        AsuraLockProperties properties = new AsuraLockProperties();

        assertThat(properties.getWaitTime()).isEqualTo(Duration.ofSeconds(3));
        assertThat(properties.getLeaseTimeSeconds()).isEqualTo(-1);
        assertThat(properties.getKeyPrefix()).isEqualTo("asura:lock");
    }

    @Test
    @DisplayName("负租期统一换算成 -1ms，让 Redisson 启用看门狗")
    void negativeLeaseKeepsWatchdogSentinel() {
        AsuraLockProperties properties = new AsuraLockProperties();

        properties.setLeaseTimeSeconds(-1);
        assertThat(properties.leaseTime()).isEqualTo(Duration.ofMillis(-1));

        properties.setLeaseTimeSeconds(-5);
        assertThat(properties.leaseTime()).isEqualTo(Duration.ofMillis(-1));
    }

    @Test
    @DisplayName("非负租期按秒换算")
    void positiveLeaseConvertsToSeconds() {
        AsuraLockProperties properties = new AsuraLockProperties();
        properties.setLeaseTimeSeconds(0);
        assertThat(properties.leaseTime()).isEqualTo(Duration.ZERO);

        properties.setLeaseTimeSeconds(30);
        assertThat(properties.leaseTime()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("等待时间写成 null 或负数直接拒，不许静默退化成“只试一次”")
    void rejectsInvalidWaitTime() {
        AsuraLockProperties properties = new AsuraLockProperties();

        assertThatThrownBy(() -> properties.setWaitTime(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.lock.wait-time");
        assertThatThrownBy(() -> properties.setWaitTime(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.lock.wait-time");

        assertThat(properties.getWaitTime()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("前缀为空会让多个应用撞到同一个 key，必须拒")
    void rejectsBlankKeyPrefix() {
        AsuraLockProperties properties = new AsuraLockProperties();

        assertThatThrownBy(() -> properties.setKeyPrefix(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.lock.key-prefix");
        assertThatThrownBy(() -> properties.setKeyPrefix("  "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(properties.getKeyPrefix()).isEqualTo("asura:lock");
    }

    @Test
    @DisplayName("setter 全部生效")
    void setters() {
        AsuraLockProperties properties = new AsuraLockProperties();
        properties.setWaitTime(Duration.ofMillis(500));
        properties.setKeyPrefix("other:lock");

        assertThat(properties.getWaitTime()).isEqualTo(Duration.ofMillis(500));
        assertThat(properties.getKeyPrefix()).isEqualTo("other:lock");
    }
}