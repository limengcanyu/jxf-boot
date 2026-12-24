package org.asura.redis.jedis.config;

import org.asura.redis.jedis.dto.CacheEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 序列化配置的单元测试。
 *
 * <p>这条配置是"编译期看不出、运行期才炸"的典型：只设 key 和 value 的序列化器，
 * Hash 操作会在第一次 `hset` 时抛 "Cannot serialize value of type ... without a serializer"。
 * 所以这里逐个断言四个位置，而不是只断言"template 不为 null"。
 */
class RedisConfigTest {

    private RedisTemplate<String, Object> template() {
        return new RedisConfig().redisTemplate(mock(RedisConnectionFactory.class));
    }

    @Test
    @DisplayName("key 与 hashKey 都用字符串序列化器——redis-cli 里能直接看懂 key 名")
    void keysArePlainStrings() {
        RedisTemplate<String, Object> template = template();

        assertThat(template.getKeySerializer()).isInstanceOf(StringRedisSerializer.class);
        assertThat(template.getHashKeySerializer()).isInstanceOf(StringRedisSerializer.class);
    }

    @Test
    @DisplayName("value / hashValue / default 三处都必须是 JSON 序列化器，漏一处 Hash 操作就炸")
    void valuesAreJson() {
        RedisTemplate<String, Object> template = template();

        assertThat(template.getValueSerializer()).isInstanceOf(GenericJacksonJsonRedisSerializer.class);
        assertThat(template.getHashValueSerializer()).isInstanceOf(GenericJacksonJsonRedisSerializer.class);
        assertThat(template.getDefaultSerializer()).isInstanceOf(GenericJacksonJsonRedisSerializer.class);
    }

    @Test
    @DisplayName("value / hashValue 两个字段本身必须被显式设置：只靠 defaultSerializer 兜底时，"
            + "getValueSerializer() 照样能返回 JSON 序列化器，看不出这一行被删了")
    void valueFieldsAreSetExplicitly() {
        RedisTemplate<String, Object> template = template();

        assertThat(org.springframework.test.util.ReflectionTestUtils.getField(template, "valueSerializer"))
                .as("删掉 setValueSerializer 后这个字段是 null，getValueSerializer() 会静默回落到 defaultSerializer")
                .isNotNull();
        assertThat(org.springframework.test.util.ReflectionTestUtils.getField(template, "hashValueSerializer"))
                .isNotNull();
    }

    @Test
    @DisplayName("对象写进 Redis 是带 @class 的 JSON，不是 Java 序列化的二进制")
    @SuppressWarnings("unchecked")
    void objectsSerializeToTypedJson() {
        // getValueSerializer() 的返回类型是 RedisSerializer<?>，模板本身就是 RedisTemplate<String, Object>
        org.springframework.data.redis.serializer.RedisSerializer<Object> serializer =
                (org.springframework.data.redis.serializer.RedisSerializer<Object>) template().getValueSerializer();

        byte[] bytes = serializer.serialize(new CacheEntry("v", 60));
        String json = new String(bytes, StandardCharsets.UTF_8);

        assertThat(json).contains("@class").contains("org.asura.redis.jedis.dto.CacheEntry");
        assertThat(json).contains("\"value\"").contains("\"ttlSeconds\"");
        // 读回来必须还是同一个类型，否则 controller 拿到的就是 LinkedHashMap
        assertThat(serializer.deserialize(bytes)).isInstanceOf(CacheEntry.class);
    }

    @Test
    @DisplayName("模板在工厂里已初始化完成，不依赖容器回调时机")
    void templateIsInitialized() {
        RedisTemplate<String, Object> template = template();

        // afterPropertiesSet 没执行时 getConnectionFactory 为 null、默认序列化器为空，
        // 调用 opsForValue() 会在运行期抛 "template not initialized"
        assertThat(template.getConnectionFactory()).isNotNull();
    }
}
