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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    @Test
    @DisplayName("自增：TTL 为 0 或负数直接拒，不能交给 Redis 的 EXPIRE——它会把刚写的 key 当场删掉")
    void incrementRejectsNonPositiveTtl() {
        // 实测 `?ttlSeconds=0` 与 `-5` 都是 200 + value=1 + ttlSeconds=0：INCR 写进去，
        // Lua 里的 EXPIRE 0 立刻删掉，下一次又回到 1——计数器失效而客户端看不出来
        assertThatThrownBy(() -> service.increment("hits", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ttl 必须是正数");
        assertThatThrownBy(() -> service.increment("hits", Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("收到 -5");
        assertThatThrownBy(() -> service.increment("hits", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为 null");

        verify(template, org.mockito.Mockito.never())
                .execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    @DisplayName("自增：TTL 超过 Redis 上限直接拒，不再被服务端翻成 invalid expire time 的 500")
    void incrementRejectsTtlBeyondRedisLimit() {
        // Redis 把秒换成毫秒再判上限，9999999999999999 秒溢出 → ERR invalid expire time → 500
        assertThatThrownBy(() -> service.increment("hits", Duration.ofSeconds(9_999_999_999_999_999L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Redis 上限");

        verify(template, org.mockito.Mockito.never())
                .execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    @DisplayName("自增：TTL 恰好等于 Redis 上限要放行——边界是 上限+1 才拒，不是到上限就拒")
    void incrementAllowsTtlExactlyAtRedisLimit() {
        stubExecute(7L);

        assertThat(service.increment("hits", Duration.ofSeconds(Long.MAX_VALUE / 1000))).isEqualTo(7L);
    }

    @Test
    @DisplayName("限流：limit 恰好为 1 是合法的——最严格的限流就是每秒 1 次，不能连它一起拒掉")
    void tryAcquireAllowsLimitOfOne() {
        stubExecuteTwoArgs(1L);

        assertThat(service.tryAcquire("api", 1, Duration.ofSeconds(1))).isTrue();
    }

    @Test
    @DisplayName("限流：limit 为 0 或负数直接拒，否则这个 name 会被恒 429 封死")
    void tryAcquireRejectsNonPositiveLimit() {
        assertThatThrownBy(() -> service.tryAcquire("api", 0, Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit 必须是正整数");
        assertThatThrownBy(() -> service.tryAcquire("api", -3, Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("收到 -3");

        verify(template, org.mockito.Mockito.never())
                .execute(any(RedisScript.class), anyList(), any(), any());
    }

    @Test
    @DisplayName("限流：窗口为 0 也要拒，理由和自增的 TTL 一样——EXPIRE 0 会删掉计数 key")
    void tryAcquireRejectsNonPositiveWindow() {
        assertThatThrownBy(() -> service.tryAcquire("api", 3, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ttl 必须是正数");
    }

}
