package org.asura.sse.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置兜底。这几个值全是"配错了才炸"的类型：心跳间隔缺省会让连接被代理掐断，
 * 缓冲为 0 或负数会让断线补发整段失效。
 */
class SsePropertiesTest {

    @Test
    @DisplayName("全网关默认：5 分钟超时、15 秒心跳、100 条缓冲、允许任意来源")
    void allNullFallBackToDefaults() {
        SseProperties properties = new SseProperties(null, null, 0, null);

        assertThat(properties.timeout()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.heartbeatInterval()).isEqualTo(Duration.ofSeconds(15));
        assertThat(properties.replayBufferSize()).isEqualTo(100);
        assertThat(properties.allowedOrigins()).containsExactly("*");
    }

    @Test
    @DisplayName("显式配置原样保留")
    void explicitValuesAreKept() {
        SseProperties properties = new SseProperties(
                Duration.ofMinutes(30), Duration.ofSeconds(5), 500, List.of("https://a.example", "https://b.example"));

        assertThat(properties.timeout()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.heartbeatInterval()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.replayBufferSize()).isEqualTo(500);
        assertThat(properties.allowedOrigins()).containsExactly("https://a.example", "https://b.example");
    }

    @Test
    @DisplayName("缓冲大小 <=0 归一到 100：0 会让 after() 永远为空，补发等于没有")
    void nonPositiveBufferSizeFallsBack() {
        assertThat(new SseProperties(null, null, -1, null).replayBufferSize()).isEqualTo(100);
        assertThat(new SseProperties(null, null, 1, null).replayBufferSize()).as("正数不该被改").isEqualTo(1);
    }

    @Test
    @DisplayName("来源为空列表等同未配置，回到 *")
    void emptyOriginsFallBackToWildcard() {
        assertThat(new SseProperties(null, null, 10, List.of()).allowedOrigins()).containsExactly("*");
    }
}