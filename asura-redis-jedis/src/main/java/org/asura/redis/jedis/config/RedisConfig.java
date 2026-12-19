package org.asura.redis.jedis.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * RedisTemplate 的序列化配置。
 *
 * <p>{@link RedisConnectionFactory} 由 Spring Boot 自动配置提供。本模块在 pom 里排除了
 * {@code lettuce-core}，Boot 检测到 classpath 上有 jedis 就会改成
 * {@code JedisConnectionFactory}——<b>这是换驱动的全部代价，业务代码一行不用改</b>，
 * 因为 {@code RedisTemplate} 面向的是 {@code RedisConnectionFactory} 抽象。
 *
 * <p>序列化四件套一次设齐：key / hashKey 用 {@link StringRedisSerializer}（redis-cli 里能直接看懂），
 * value / hashValue 用 JSON。只设 key 和 value 会让 Hash 操作在运行期报
 * "Cannot serialize value of type ... without a serializer"，编译期完全看不出来。
 *
 * <p>用 {@link GenericJacksonJsonRedisSerializer}（Jackson 3，Boot 4 的默认 JSON 栈）而不是
 * 旧的 {@code GenericJackson2JsonRedisSerializer}：后者基于 Jackson 2，多引一套反射与注解包，
 * 两条 JSON 通路混用容易在类型处理上出分歧。
 */
@Configuration
public class RedisConfig {

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        StringRedisSerializer keySerializer = new StringRedisSerializer();
        GenericJacksonJsonRedisSerializer valueSerializer = jsonSerializer();

        template.setKeySerializer(keySerializer);
        template.setHashKeySerializer(keySerializer);
        template.setValueSerializer(valueSerializer);
        template.setHashValueSerializer(valueSerializer);
        template.setDefaultSerializer(valueSerializer);
        template.afterPropertiesSet();
        return template;
    }

    /**
     * 带类型信息的 JSON 序列化器。
     *
     * <p>写入的类型信息（{@code @class}）由 {@link BasicPolymorphicTypeValidator} 白名单约束：
     * 只允许本模块的实体和少数 JDK 容器。不加限制的默认类型（{@code enableUnsafeDefaultTyping}）
     * 等于把反序列化变成一个可以构造任意类的入口——Redis 里只要能写数据，就能触发 {@code new} 链。
     */
    private static GenericJacksonJsonRedisSerializer jsonSerializer() {
        return GenericJacksonJsonRedisSerializer.create(builder -> builder
                .enableDefaultTyping(BasicPolymorphicTypeValidator.builder()
                        .allowIfSubType("org.asura.redis.jedis")
                        .allowIfSubType("java.util")
                        .allowIfSubType("java.lang")
                        .build()));
    }
}
