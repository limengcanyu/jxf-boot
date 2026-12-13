package org.asura.rabbitmq.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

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

    private static AsuraRabbitProperties bind(Map<String, String> source) {
        Binder binder = new Binder(new MapConfigurationPropertySource(source));
        // bindOrCreate：没有任何配置项时也要造出实例，让 @DefaultValue 生效
        return binder.bindOrCreate("asura.rabbit", Bindable.of(AsuraRabbitProperties.class));
    }
}