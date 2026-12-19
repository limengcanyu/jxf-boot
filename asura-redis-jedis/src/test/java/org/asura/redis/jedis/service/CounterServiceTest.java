package org.asura.redis.jedis.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 计数与限流的单元测试。
 *
 * <p>Lua 脚本本身要在真 Redis 上才算数（见 {@code RedisDemoIT}），这里钉的是脚本调用契约：
 * KEYS/ARGV 的顺序、单位、以及 null 返回值怎么兜——这几处写错，真 Redis 上一样是错的。
 */
class CounterServiceTest {

    private StringRedisTemplate template;

    private CounterService service;

    @BeforeEach
    void setUp() {
        template = mock(StringRedisTemplate.class);
        service = new CounterService(template);
    }

    /** 脚本只吃一个 ARGV（自增）。 */
    @SuppressWarnings("unchecked")
    private void stubExecute(Long result) {
        when(template.execute(any(RedisScript.class), anyList(), any())).thenReturn(result);
    }

    /** 脚本吃两个 ARGV（限流）：varargs 长度不同就是不同的桩，一个桩顶不了两个。 */
    @SuppressWarnings("unchecked")
    private void stubExecuteTwoArgs(Long result) {
        when(template.execute(any(RedisScript.class), anyList(), any(), any())).thenReturn(result);
    }

    @Test
    @DisplayName("自增：KEYS 是带前缀的 key，ARGV 是秒数（传毫秒会让窗口放大 1000 倍）")
    void incrementPassesKeyAndTtlSeconds() {
        stubExecute(7L);

        assertThat(service.increment("login", Duration.ofSeconds(60))).isEqualTo(7L);

        ArgumentCaptor<RedisScript<Long>> script = ArgumentCaptor.forClass(RedisScript.class);
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Object> argv = ArgumentCaptor.forClass(Object.class);
        verify(template).execute(script.capture(), keys.capture(), argv.capture());

        assertThat(keys.getValue()).containsExactly("asura:counter:login");
        assertThat(argv.getValue()).isEqualTo("60");
        // 脚本必须声明返回类型，否则 StringRedisTemplate 只能按 byte[] 解，强转会炸
        assertThat(script.getValue().getResultType()).isEqualTo(Long.class);
    }

    @Test
    @DisplayName("自增脚本返回 null 时降级成 0，而不是抛 NPE")
    void incrementNullBecomesZero() {
        stubExecute(null);

        assertThat(service.increment("login", Duration.ofSeconds(60))).isZero();
    }

    @Test
    @DisplayName("限流：脚本返回 1 才放行")
    void tryAcquireAllowsOnlyOne() {
        stubExecuteTwoArgs(1L);

        assertThat(service.tryAcquire("api", 3, Duration.ofSeconds(10))).isTrue();
    }

    @Test
    @DisplayName("限流：返回 0 表示超阈值")
    void tryAcquireRejectsZero() {
        stubExecuteTwoArgs(0L);

        assertThat(service.tryAcquire("api", 3, Duration.ofSeconds(10))).isFalse();
    }

    @Test
    @DisplayName("限流：返回 null 一律拒绝——拿不到判定结果时不能放行")
    void tryAcquireRejectsNull() {
        stubExecuteTwoArgs(null);

        assertThat(service.tryAcquire("api", 3, Duration.ofSeconds(10))).isFalse();
    }

    @Test
    @DisplayName("限流：limit 与 window 按 ARGV 顺序传，且走 limit: 子命名空间")
    void tryAcquirePassesLimitThenWindow() {
        stubExecuteTwoArgs(1L);

        service.tryAcquire("api", 5, Duration.ofSeconds(30));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Object> a1 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> a2 = ArgumentCaptor.forClass(Object.class);
        verify(template).execute(any(RedisScript.class), keys.capture(), a1.capture(), a2.capture());

        assertThat(keys.getValue()).containsExactly("asura:counter:limit:api");
        assertThat(a1.getValue()).isEqualTo("5");
        assertThat(a2.getValue()).isEqualTo("30");
    }

    @Test
    @DisplayName("读当前值：key 不存在返回 0")
    @SuppressWarnings("unchecked")
    void currentDefaultsToZero() {
        org.springframework.data.redis.core.ValueOperations<String, String> ops =
                mock(org.springframework.data.redis.core.ValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        when(ops.get("asura:counter:login")).thenReturn(null);
        when(ops.get("asura:counter:paid")).thenReturn("42");

        assertThat(service.current("login")).isZero();
        assertThat(service.current("paid")).isEqualTo(42L);
    }

    @Test
    @DisplayName("TTL：null 与负数（-1 无过期、-2 不存在）都归零，不能返回负的 Duration")
    void ttlNormalizesNonPositive() {
        when(template.getExpire("asura:counter:a")).thenReturn(null);
        when(template.getExpire("asura:counter:b")).thenReturn(-1L);
        when(template.getExpire("asura:counter:c")).thenReturn(-2L);
        when(template.getExpire("asura:counter:d")).thenReturn(30L);

        assertThat(service.ttl("a")).isEqualTo(Duration.ZERO);
        assertThat(service.ttl("b")).isEqualTo(Duration.ZERO);
        assertThat(service.ttl("c")).isEqualTo(Duration.ZERO);
        assertThat(service.ttl("d")).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("重置只删本计数器的 key")
    void resetDeletesPrefixedKey() {
        service.reset("login");

        verify(template).delete(eq("asura:counter:login"));
    }
}
