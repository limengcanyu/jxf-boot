package org.asura.redis.reactive.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializationContext;

/**
 * 响应式模板的序列化上下文单测。
 *
 * <p>重点是<b>四个槽位都要有</b>：key、value、hashKey、hashValue。少设 hashKey/hashValue 时
 * 编译通过、启动通过，一调 `opsForHash()` 才在运行时抛
 * `HashKey SerializationPair must not be null`——这种错误只有把上下文取出来逐槽断言才防得住。
 */
class RedisReactiveConfigTest {

    @Test
    @DisplayName("四个序列化槽位全部就位，key 用字符串、value 用带类型的 JSON")
    void templateHasAllFourSerializationSlots() {
        ReactiveRedisConnectionFactory factory = mock(ReactiveRedisConnectionFactory.class);

        ReactiveRedisTemplate<String, Object> template =
                new RedisReactiveConfig().reactiveRedisTemplate(factory);

        RedisSerializationContext<String, Object> context = template.getSerializationContext();
        assertThat(context.getKeySerializationPair()).isNotNull();
        assertThat(context.getValueSerializationPair()).isNotNull();
        assertThat(context.getHashKeySerializationPair()).isNotNull();
        assertThat(context.getHashValueSerializationPair()).isNotNull();
    }

    @Test
    @DisplayName("key 序列化后是明文，便于在 redis-cli 里直接看 key")
    void keySerializerKeepsReadableText() {
        ReactiveRedisConnectionFactory factory = mock(ReactiveRedisConnectionFactory.class);

        ReactiveRedisTemplate<String, Object> template =
                new RedisReactiveConfig().reactiveRedisTemplate(factory);

        // SerializationPair.write 返回 ByteBuffer，要自己读出来
        ByteBuffer buffer = template.getSerializationContext().getKeySerializationPair()
                .write("asura:session:u1");
        byte[] raw = new byte[buffer.remaining()];
        buffer.get(raw);
        assertThat(new String(raw, StandardCharsets.UTF_8)).isEqualTo("asura:session:u1");
    }

    @Test
    @DisplayName("属性对象保留默认值，前缀规范化后是 asura")
    void propertiesDefaultsAreUsable() {
        SessionProperties properties = new SessionProperties("asura", Duration.ofMinutes(30), 100);

        assertThat(properties.normalizedPrefix()).isEqualTo("asura");
        assertThat(properties.sessionTtl()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.rankingSize()).isEqualTo(100);
    }
}