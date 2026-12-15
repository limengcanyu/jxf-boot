package org.asura.redisson.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.codec.JsonJacksonCodec;
import org.redisson.config.Config;
import org.redisson.spring.starter.RedissonAutoConfigurationCustomizer;

/**
 * Redisson 的定制只有两件事：换 JSON 编解码、把线程数按 CPU 放大。
 *
 * <p>编解码这块最容易出隐性故障：{@code new JsonJacksonCodec()} 内部是裸的 ObjectMapper，
 * 不装 {@code JavaTimeModule} 时 {@code Instant} 会被写成浮点秒数，
 * 服务端反序列化才抛 {@code InvalidDefinitionException}——错误出现在离现场很远的地方。
 * 所以这里直接验证"时间写成字符串、能读回来、未知字段不炸"。
 */
class RedissonConfigTest {

    private final RedissonConfig config = new RedissonConfig();

    private static ObjectMapper objectMapper() throws Exception {
        Method method = RedissonConfig.class.getDeclaredMethod("objectMapper");
        method.setAccessible(true);
        return (ObjectMapper) method.invoke(null);
    }

    @Test
    @DisplayName("定制器把 codec 换成 JSON，并把线程数按 CPU 核数放大（下限 4）")
    void customizerConfiguresCodecAndThreads() {
        Config redisson = new Config();
        RedissonAutoConfigurationCustomizer customizer = config.redissonCustomizer();

        customizer.customize(redisson);

        int expected = Math.max(4, Runtime.getRuntime().availableProcessors() * 2);
        assertThat(redisson.getCodec()).isInstanceOf(JsonJacksonCodec.class);
        assertThat(redisson.getThreads()).isEqualTo(expected);
        assertThat(redisson.getNettyThreads()).isEqualTo(expected);
    }

    @Test
    @DisplayName("时间类型写成字符串，不是浮点秒数")
    void datesAreWrittenAsIsoStrings() throws Exception {
        String json = objectMapper().writeValueAsString(Instant.parse("2026-01-02T03:04:05Z"));

        assertThat(json).isEqualTo("\"2026-01-02T03:04:05Z\"");
    }

    @Test
    @DisplayName("时间能往返：装没装 JavaTimeModule，差别就在这里")
    void datesSurviveRoundTrip() throws Exception {
        ObjectMapper mapper = objectMapper();
        Instant source = Instant.parse("2026-01-02T03:04:05Z");

        Instant restored = mapper.readValue(mapper.writeValueAsString(source), Instant.class);

        assertThat(restored).isEqualTo(source);
    }

    @Test
    @DisplayName("多出来的字段不炸：跨版本升级时旧数据仍能读")
    void unknownPropertiesAreIgnored() throws Exception {
        ObjectMapper mapper = objectMapper();

        Sample parsed = mapper.readValue("{\"name\":\"asura\",\"removedInV2\":true}", Sample.class);

        assertThat(parsed.name()).isEqualTo("asura");
    }

    /** 只为验"未知字段"策略，等价于业务 DTO。 */
    record Sample(String name) {
    }
}