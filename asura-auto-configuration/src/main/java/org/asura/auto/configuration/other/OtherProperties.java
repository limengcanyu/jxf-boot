package org.asura.auto.configuration.other;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 自动配置的属性。
 *
 * <p>用 record + 构造绑定，属性不可变；默认值写在 {@link DefaultValue} 上，配置文件里不写也能起。</p>
 *
 * @param enabled  是否装配 {@link OtherGreeter}，默认 {@code true}
 * @param greeting 打招呼用的前缀，默认 {@code Hello}
 */
@ConfigurationProperties("asura.other")
public record OtherProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("Hello") String greeting) {
}