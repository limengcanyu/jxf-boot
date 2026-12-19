package org.asura.configuration.processor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 业务属性。
 *
 * <p>用 record + 构造绑定：属性不可变，默认值写在 {@link DefaultValue} 上，配置文件里不写也能起。
 * 不需要 Lombok 的 {@code @Data}，也不需要 setter——构造绑定不走 setter。</p>
 *
 * @param name 处理器名字，默认 asura
 */
@ConfigurationProperties("processor")
public record ProcessorProperties(@DefaultValue("asura") String name) {
}