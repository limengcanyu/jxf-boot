package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 限流脚本的调用契约。
 *
 * <p>脚本本身要在真 Redis 上验（`RateLimiterIT`），这里钉的是三件事：
 * 参数单位（毫秒）、key 里带窗口（窗口变了就换 key）、以及返回值异常时宁可抛错也不放行。
 */
class RateLimiterServiceTest {

    private StringRedisTemplate template;

    private RateLimiterService service;

    @BeforeEach
    void setUp() {
        template = mock(StringRedisTemplate.class);
        service = new RateLimiterService(template, new RedisKeys("asura"));
    }

    @SuppressWarnings("unchecked")
    private void stubReply(List<?> reply) {
        when(template.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(reply);
    }

    @Test
    @DisplayName("未超限：allowed=true，remaining = limit - current")
    void allowedWithinLimit() {
        stubReply(List.of(2L, 8500L));

        RateLimitResult result = service.tryAcquire("user:U-1", 3, Duration.ofSeconds(10));

        assertThat(result.allowed()).isTrue();
        assertThat(result.current()).isEqualTo(2);
        assertThat(result.limit()).isEqualTo(3);
        assertThat(result.remaining()).isEqualTo(1);
        assertThat(result.retryAfterMillis()).isEqualTo(8500);
        assertThat(result.key()).isEqualTo("asura:rate:user:U-1:10000");
    }

    @Test
    @DisplayName("超限：allowed=false，remaining 不会出现负数")
    void rejectedBeyondLimit() {
        stubReply(List.of(5L, 3000L));

        RateLimitResult result = service.tryAcquire("api:/orders", 3, Duration.ofSeconds(10));

        assertThat(result.allowed()).isFalse();
        assertThat(result.remaining()).isZero();
        assertThat(result.retryAfterMillis()).isEqualTo(3000);
    }

    @Test
    @DisplayName("TTL 为负（键没有过期时间）时归一成 0，避免 Retry-After 变负数")
    void negativeTtlIsClamped() {
        stubReply(List.of(1L, -1L));

        RateLimitResult result = service.tryAcquire("user:U-1", 3, Duration.ofSeconds(10));

        assertThat(result.retryAfterMillis()).isZero();
    }

    @Test
    @DisplayName("key 里带窗口毫秒数：窗口长度不同就是不同的计数桶")
    void keyIncludesWindowMillis() {
        stubReply(List.of(1L, 100L));

        service.tryAcquire("user:U-1", 3, Duration.ofMillis(2500));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(template).execute(any(RedisScript.class), keys.capture(), anyString());
        assertThat(keys.getValue()).containsExactly("asura:rate:user:U-1:2500");
    }

    @Test
    @DisplayName("脚本返回 null 或元素不足时抛错——拿不到判定结果绝不能当作放行")
    void malformedReplyThrows() {
        stubReply(null);
        assertThatThrownBy(() -> service.tryAcquire("a", 1, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("限流脚本返回异常");

        stubReply(List.of(1L));
        assertThatThrownBy(() -> service.tryAcquire("a", 1, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("limit <= 0 直接拒绝，避免写出\"永远超限\"的配置")
    void nonPositiveLimitIsRejected() {
        assertThatThrownBy(() -> service.tryAcquire("a", 0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit");
        assertThatThrownBy(() -> service.tryAcquire("a", -1, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("window 为 null/零/负数都拒绝——否则 key 里会出现 0 或负窗口")
    void invalidWindowIsRejected() {
        assertThatThrownBy(() -> service.tryAcquire("a", 1, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("window");
        assertThatThrownBy(() -> service.tryAcquire("a", 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.tryAcquire("a", 1, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("亚毫秒窗口拒绝：toMillis() 截断成 0，脚本里 PEXPIRE key 0 会把计数器删掉，限流等于没开")
    void subMillisecondWindowIsRejected() {
        assertThatThrownBy(() -> service.tryAcquire("a", 1, Duration.ofNanos(500_000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("毫秒");
        // 参数没通过校验，脚本一次都不该发出去
        verifyNoInteractions(template);
    }
}
