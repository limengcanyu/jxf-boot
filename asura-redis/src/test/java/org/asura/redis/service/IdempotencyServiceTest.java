package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

class IdempotencyServiceTest {

    private StringRedisTemplate template;

    private ValueOperations<String, String> ops;

    private IdempotencyService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        template = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        service = new IdempotencyService(template, new RedisKeys("asura"));
    }

    @Test
    @DisplayName("tryBegin 用 SET NX 抢占，返回 true 才允许执行业务")
    void tryBeginUsesSetIfAbsent() {
        when(ops.setIfAbsent("asura:idem:pay-1", "PROCESSING", Duration.ofMinutes(5))).thenReturn(true);

        assertThat(service.tryBegin("pay-1", Duration.ofMinutes(5))).isTrue();
    }

    @Test
    @DisplayName("tryBegin 返回 false（键已存在）表示重复请求")
    void tryBeginReturnsFalseWhenPresent() {
        when(ops.setIfAbsent(eq("asura:idem:pay-1"), eq("PROCESSING"), eq(Duration.ofMinutes(5))))
                .thenReturn(Boolean.FALSE);

        assertThat(service.tryBegin("pay-1", Duration.ofMinutes(5))).isFalse();
    }

    @Test
    @DisplayName("TTL 为 0/负数/null 直接拒绝：SET PX 0 在 Redis 侧报 invalid expire time")
    void rejectsNonPositiveTtl() {
        assertThatThrownBy(() -> service.tryBegin("pay-1", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("TTL");
        assertThatThrownBy(() -> service.tryBegin("pay-1", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.markDone("pay-1", "O-1", Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(ops);
    }

    @Test
    @DisplayName("markDone 存 DONE|结果，重放时能取回同一订单号")
    void markDoneStoresPayloadWithPrefix() {
        service.markDone("pay-1", "O-123", Duration.ofMinutes(5));

        verify(ops).set("asura:idem:pay-1", "DONE|O-123", Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("markDone 的 payload 为 null 时存空串，不能拼出 \"DONE|null\"")
    void markDoneWithNullPayload() {
        service.markDone("pay-1", null, Duration.ofMinutes(5));

        verify(ops).set("asura:idem:pay-1", "DONE|", Duration.ofMinutes(5));
    }

    @Test
    @DisplayName("completedResult：DONE 前缀才返回值，处理中与不存在都返回 empty")
    void completedResultOnlyForDone() {
        when(ops.get("asura:idem:a")).thenReturn("DONE|O-1");
        when(ops.get("asura:idem:b")).thenReturn("PROCESSING");
        when(ops.get("asura:idem:c")).thenReturn(null);

        assertThat(service.completedResult("a")).contains("O-1");
        assertThat(service.completedResult("b")).isEmpty();
        assertThat(service.completedResult("c")).isEmpty();
    }

    @Test
    @DisplayName("isProcessing 只认 PROCESSING，DONE 不算处理中")
    void isProcessingOnlyForProcessing() {
        when(ops.get("asura:idem:a")).thenReturn("PROCESSING");
        when(ops.get("asura:idem:b")).thenReturn("DONE|O-1");

        assertThat(service.isProcessing("a")).isTrue();
        assertThat(service.isProcessing("b")).isFalse();
    }

    @Test
    @DisplayName("release 删键，允许失败后重试")
    void releaseDeletesKey() {
        service.release("pay-1");

        verify(template).delete("asura:idem:pay-1");
    }
}
