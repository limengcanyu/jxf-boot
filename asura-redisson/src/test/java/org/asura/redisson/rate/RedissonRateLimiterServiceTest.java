package org.asura.redisson.rate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分布式令牌桶限流。
 */
class RedissonRateLimiterServiceTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);
    private final RRateLimiter limiter = mock(RRateLimiter.class);
    private final RedissonRateLimiterService service = new RedissonRateLimiterService(redissonClient);

    @Test
    @DisplayName("每次调用都先 trySetRate（幂等）再 tryAcquire，返回带上下文的快照")
    void tryAcquireInitializesAndReadsState() {
        when(redissonClient.getRateLimiter("asura:rate:api")).thenReturn(limiter);
        when(limiter.tryAcquire()).thenReturn(true);
        when(limiter.availablePermits()).thenReturn(9L);

        RedissonRateLimiterService.RateLimitState state =
                service.tryAcquire("api", 10, Duration.ofSeconds(1));

        verify(limiter).trySetRate(RateType.OVERALL, 10, Duration.ofSeconds(1));
        assertThat(state.name()).isEqualTo("api");
        assertThat(state.allowed()).isTrue();
        assertThat(state.availablePermits()).isEqualTo(9L);
        assertThat(state.permitsPerWindow()).isEqualTo(10L);
        assertThat(state.windowMillis()).isEqualTo(1_000L);
    }

    @Test
    @DisplayName("令牌耗尽时 allowed=false，仍然返回快照（让调用方决定怎么拒绝）")
    void tryAcquireDenied() {
        when(redissonClient.getRateLimiter("asura:rate:api")).thenReturn(limiter);
        when(limiter.tryAcquire()).thenReturn(false);
        when(limiter.availablePermits()).thenReturn(0L);

        RedissonRateLimiterService.RateLimitState state =
                service.tryAcquire("api", 10, Duration.ofSeconds(1));

        assertThat(state.allowed()).isFalse();
        assertThat(state.availablePermits()).isZero();
    }

    @Test
    @DisplayName("permits <= 0 直接拒绝，不打到 Redis")
    void rejectsNonPositivePermits() {
        assertThatThrownBy(() -> service.tryAcquire("api", 0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("permits");
        assertThatThrownBy(() -> service.tryAcquire("api", -1, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("window 为 null / 0 / 负数都拒绝")
    void rejectsBadWindow() {
        assertThatThrownBy(() -> service.tryAcquire("api", 1, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("window");
        assertThatThrownBy(() -> service.tryAcquire("api", 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.tryAcquire("api", 1, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("reset 走带前缀的 key，并返回 Redis 的删除结果")
    void resetUsesPrefixedKey() {
        when(redissonClient.getRateLimiter("asura:rate:api")).thenReturn(limiter);
        when(limiter.delete()).thenReturn(true);

        assertThat(service.reset("api")).isTrue();
        verify(redissonClient).getRateLimiter("asura:rate:api");
    }

    @Test
    @DisplayName("reset 必须原样返回 Redis 的删除结果：key 本来就不存在时是 false，写成 return true 会骗调用方")
    void resetPropagatesFalseWhenKeyMissing() {
        when(redissonClient.getRateLimiter("asura:rate:api")).thenReturn(limiter);
        when(limiter.delete()).thenReturn(false);

        assertThat(service.reset("api")).isFalse();
    }
}