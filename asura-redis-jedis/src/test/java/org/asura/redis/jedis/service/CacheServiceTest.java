package org.asura.redis.jedis.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 缓存读写的单元测试：只验"调用形状"——key 有没有拼前缀、
 * value 有没有带 TTL、null 返回值有没有被吞成 false。
 */
class CacheServiceTest {

    private RedisTemplate<String, Object> template;

    private ValueOperations<String, Object> valueOps;

    private CacheService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        template = mock(RedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        service = new CacheService(template);
    }

    @Test
    @DisplayName("写缓存：key 自动带前缀，TTL 一起下发（不带 TTL 就等于永不过期）")
    void putAddsPrefixAndTtl() {
        Duration ttl = Duration.ofSeconds(30);

        service.put("user:1", "张三", ttl);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(key.capture(), eq("张三"), eq(ttl));
        assertThat(key.getValue()).isEqualTo("asura:cache:user:1");
    }

    @Test
    @DisplayName("读缓存命中返回 Optional.of，值原样透出")
    void getReturnsValue() {
        when(valueOps.get("asura:cache:user:1")).thenReturn("张三");

        assertThat(service.get("user:1")).contains("张三");
    }

    @Test
    @DisplayName("读缓存未命中返回 empty，不是 Optional.of(null)")
    void getMissingIsEmpty() {
        when(valueOps.get("asura:cache:none")).thenReturn(null);

        assertThat(service.get("none")).isEmpty();
    }

    @Test
    @DisplayName("删除成功返回 true")
    void evictReturnsTrueWhenDeleted() {
        when(template.delete("asura:cache:user:1")).thenReturn(Boolean.TRUE);

        assertThat(service.evict("user:1")).isTrue();
    }

    @Test
    @DisplayName("删除返回 false / null 一律当 false——直接拆箱会在 null 上抛 NPE")
    void evictTreatsFalseAndNullAsFalse() {
        when(template.delete("asura:cache:a")).thenReturn(Boolean.FALSE);
        when(template.delete("asura:cache:b")).thenReturn(null);

        assertThat(service.evict("a")).isFalse();
        assertThat(service.evict("b")).isFalse();
    }
    @Test
    @DisplayName("写 null 直接拒：写进去的是字面量 null，读回来一律未命中——200 成功但缓存永远读不到")
    void putRejectsNullValue() {
        // 实测 POST {"value":null} 返回 200，keys 里 asura:cache:k2 也在，但 GET 永远 404
        assertThatThrownBy(() -> service.put("k", null, Duration.ofSeconds(30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为 null");

        verify(valueOps, org.mockito.Mockito.never()).set(anyString(), any(), any(Duration.class));
    }

}
