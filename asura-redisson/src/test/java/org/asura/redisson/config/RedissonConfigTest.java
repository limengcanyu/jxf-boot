package org.asura.redisson.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.netty.buffer.ByteBuf;
import java.time.Instant;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.codec.JsonJackson3Codec;
import org.redisson.config.Config;
import org.redisson.spring.starter.RedissonAutoConfigurationCustomizer;

/**
 * Redisson 的定制只有两件事：换 JSON 编解码、把线程数按 CPU 放大。
 *
 * <p>编解码这块最容易出隐性故障：写进 Redis 的内容出问题，表现是"客户端拿到 null 或一串数字，服务端什么也没打印"。
 * 这里不走我们自己的 ObjectMapper，而是直接用 {@link JsonJackson3Codec} 的编解码器——
 * 因为线上跑的就是它内部那个 mapper（带 default typing），拿另一个 mapper 测等于没测。</p>
 *
 * <p>Jackson 3 把 {@code java.time} 内建进了 databind，默认就把 {@code Instant} 写成 ISO-8601 字符串、
 * 默认忽略未知字段，所以不再需要 Jackson 2 时代的 {@code JavaTimeModule}。</p>
 */
class RedissonConfigTest {

    private final RedissonConfig config = new RedissonConfig();

    /** 与 {@code RedissonConfig} 里设置的 codec 同类型、同配置（无参构造即线上形态）。 */
    private final JsonJackson3Codec codec = new JsonJackson3Codec();

    @Test
    @DisplayName("定制器把 codec 换成 Jackson 3 的 JSON codec，并把线程数按 CPU 核数放大（下限 4）")
    void customizerConfiguresCodecAndThreads() {
        Config redisson = new Config();
        RedissonAutoConfigurationCustomizer customizer = config.redissonCustomizer();

        customizer.customize(redisson);

        int expected = Math.max(4, Runtime.getRuntime().availableProcessors() * 2);
        assertThat(redisson.getCodec()).isInstanceOf(JsonJackson3Codec.class);
        assertThat(redisson.getThreads()).isEqualTo(expected);
        assertThat(redisson.getNettyThreads()).isEqualTo(expected);
    }

    @Test
    @DisplayName("时间写成 ISO-8601 字符串，不是浮点秒数")
    void datesAreWrittenAsIsoStrings() throws Exception {
        ByteBuf buf = codec.getValueEncoder().encode(Instant.parse("2026-01-02T03:04:05Z"));
        try {
            assertThat(buf.toString(UTF_8)).isEqualTo("\"2026-01-02T03:04:05Z\"");
        } finally {
            buf.release();
        }
    }

    @Test
    @DisplayName("DTO 里的时间也是 ISO 字符串：契约对象过同一条链路")
    void dtoInstantIsWrittenAsIsoString() throws Exception {
        HelloReply reply = new HelloReply("hi", "instance-1", Instant.parse("2026-12-15T02:30:00Z"));

        ByteBuf buf = codec.getValueEncoder().encode(reply);
        try {
            assertThat(buf.toString(UTF_8)).contains("\"servedAt\":\"2026-12-15T02:30:00Z\"");
        } finally {
            buf.release();
        }
    }
}