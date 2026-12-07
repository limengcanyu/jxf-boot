package org.asura.redisson.rate;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RedissonRateLimiterIT extends AbstractRedisIntegrationTest {

    @Autowired
    private RedissonRateLimiterService rateLimiterService;

    @Test
    @DisplayName("窗口内前 N 次放行，之后拒绝")
    void shouldLimitPermitsPerWindow() {
        String name = "it-" + UUID.randomUUID();

        RedissonRateLimiterService.RateLimitState first = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));
        RedissonRateLimiterService.RateLimitState second = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));
        RedissonRateLimiterService.RateLimitState third = rateLimiterService.tryAcquire(name, 2, Duration.ofSeconds(30));

        assertThat(first.allowed()).isTrue();
        assertThat(second.allowed()).isTrue();
        assertThat(third.allowed()).isFalse();
        assertThat(third.availablePermits()).isZero();
    }

    @Test
    @DisplayName("reset 后可以重新获得配额")
    void shouldRestoreAfterReset() {
        String name = "it-" + UUID.randomUUID();
        rateLimiterService.tryAcquire(name, 1, Duration.ofSeconds(30));
        assertThat(rateLimiterService.tryAcquire(name, 1, Duration.ofSeconds(30)).allowed()).isFalse();

        rateLimiterService.reset(name);

        assertThat(rateLimiterService.tryAcquire(name, 1, Duration.ofSeconds(30)).allowed()).isTrue();
    }

    @Test
    @DisplayName("不同维度互不影响")
    void shouldIsolateByName() {
        String suffix = UUID.randomUUID().toString();
        assertThat(rateLimiterService.tryAcquire("a-" + suffix, 1, Duration.ofSeconds(30)).allowed()).isTrue();
        assertThat(rateLimiterService.tryAcquire("a-" + suffix, 1, Duration.ofSeconds(30)).allowed()).isFalse();
        assertThat(rateLimiterService.tryAcquire("b-" + suffix, 1, Duration.ofSeconds(30)).allowed()).isTrue();
    }
}