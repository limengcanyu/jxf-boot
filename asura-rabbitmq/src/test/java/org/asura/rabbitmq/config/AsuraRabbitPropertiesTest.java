package org.asura.rabbitmq.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 配置绑定：{@code @DefaultValue} 只在绑定时生效（直接 new 出来是 null），
 * 所以这里用 Binder 走真实绑定路径，否则"默认值丢了"这种问题测不出来。
 */
class AsuraRabbitPropertiesTest {

    @Test
    @DisplayName("没配 publish-timeout 时默认 3 秒，不会无限等待 broker 确认")
    void defaultsToThreeSeconds() {
        AsuraRabbitProperties properties = bind(Map.of());

        assertThat(properties.publishTimeout()).isEqualTo(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("显式配置按 yml 里的写法解析（3s / 500ms）")
    void bindsExplicitDuration() {
        assertThat(bind(Map.of("asura.rabbit.publish-timeout", "500ms")).publishTimeout())
                .isEqualTo(Duration.ofMillis(500));
        assertThat(bind(Map.of("asura.rabbit.publish-timeout", "3s")).publishTimeout())
                .isEqualTo(Duration.ofSeconds(3));
    }

        @Test
    @DisplayName("0 与负数的 publish-timeout 在绑定阶段就被拒：别让它变成「每条消息都 503」")
    void rejectsNonPositiveTimeout() {
        // 实测 --asura.rabbit.publish-timeout=0s 时 broker 完全健康，下单与广播却全 503
        // 「等待 broker 确认超时」，排查会一路查到 broker 网络上去
        assertThatThrownBy(() -> bind(Map.of("asura.rabbit.publish-timeout", "0s")))
                .as("0 秒等于「发出前就超时」")
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .as("外层是 Binder 的 BindException，原因在 cause 里")
                .hasStackTraceContaining("publish-timeout");
        assertThatThrownBy(() -> bind(Map.of("asura.rabbit.publish-timeout", "-1s")))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        // 绑定时 @DefaultValue 兜住 null，但直接 new（测试、手工装配）也必须 fail-fast
        assertThatThrownBy(() -> new AsuraRabbitProperties(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("publish-timeout");
    }

    @Test
    @DisplayName("下界 1ms 是合法的：边界只拒 0，不拒最短的正超时")
    void acceptsOneMillisecond() {
        assertThat(new AsuraRabbitProperties(Duration.ofMillis(1)).publishTimeout())
                .isEqualTo(Duration.ofMillis(1));
        assertThatThrownBy(() -> new AsuraRabbitProperties(Duration.ofMillis(0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("合法的短超时（500ms）照常绑定，校验只挡 0 与负数")
    void stillAcceptsShortPositiveTimeout() {
        assertThat(bind(Map.of("asura.rabbit.publish-timeout", "500ms")).publishTimeout())
                .isEqualTo(Duration.ofMillis(500));
    }

private static AsuraRabbitProperties bind(Map<String, String> source) {
        Binder binder = new Binder(new MapConfigurationPropertySource(source));
        // bindOrCreate：没有任何配置项时也要造出实例，让 @DefaultValue 生效
        return binder.bindOrCreate("asura.rabbit", Bindable.of(AsuraRabbitProperties.class));
    }
}