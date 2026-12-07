package org.asura.redis.service;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 Lua 固定窗口限流：配额内放行、超限拒绝、返回剩余窗口、不同维度互不影响。
 */
@SpringBootTest
class RateLimiterIT extends AbstractRedisIntegrationTest {

    @Autowired
    private RateLimiterService rateLimiterService;

    @Test
    @DisplayName("窗口内前 N 次放行，第 N+1 次拒绝")
    void shouldRejectAfterLimit() {
        String name = "it-" + UUID.randomUUID();

        RateLimitResult first = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));
        RateLimitResult second = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));
        RateLimitResult third = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));

        assertThat(first.allowed()).isTrue();
        assertThat(first.current()).isEqualTo(1);
        assertThat(first.remaining()).isEqualTo(1);
        assertThat(second.allowed()).isTrue();
        assertThat(second.remaining()).isZero();
        assertThat(third.allowed()).isFalse();
        assertThat(third.current()).isEqualTo(3);
        assertThat(third.retryAfterMillis()).isPositive();
    }

    @Test
    @DisplayName("不同限流维度互不影响")
    void shouldIsolateByKey() {
        String suffix = UUID.randomUUID().toString();
        RateLimitResult user1 = rateLimiterService.tryAcquire("user-1-" + suffix, 1, Duration.ofSeconds(30));
        RateLimitResult user1Again = rateLimiterService.tryAcquire("user-1-" + suffix, 1, Duration.ofSeconds(30));
        RateLimitResult user2 = rateLimiterService.tryAcquire("user-2-" + suffix, 1, Duration.ofSeconds(30));

        assertThat(user1.allowed()).isTrue();
        assertThat(user1Again.allowed()).isFalse();
        assertThat(user2.allowed()).isTrue();
    }

    @Test
    @DisplayName("非法参数快速失败")
    void shouldRejectIllegalArguments() {
        assertThatThrownBy(() -> rateLimiterService.tryAcquire("x", 0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rateLimiterService.tryAcquire("x", 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}