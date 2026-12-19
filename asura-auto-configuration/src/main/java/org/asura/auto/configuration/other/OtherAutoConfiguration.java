package org.asura.auto.configuration.other;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 自定义自动配置：{@code asura.other.enabled} 打开时装配一个 {@link OtherGreeter}。
 *
 * <p>三个要点：</p>
 * <ul>
 *   <li>用 {@code @AutoConfiguration} 而不是 {@code @Configuration}——后者不会被 Boot 的自动配置排序机制识别；</li>
 *   <li>注册方式是 {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}，
 *       <b>不是</b> {@code META-INF/spring.factories}。Boot 3 起 {@code spring.factories} 里的
 *       {@code EnableAutoConfiguration} 键已经不再被读取，写在那儿等于没写；</li>
 *   <li>{@code @ConditionalOnMissingBean} 让使用方可以用自己的 {@link OtherGreeter} 覆盖。</li>
 * </ul>
 */
@AutoConfiguration
@EnableConfigurationProperties(OtherProperties.class)
@ConditionalOnProperty(prefix = "asura.other", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OtherAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OtherGreeter otherGreeter(OtherProperties properties) {
        return new OtherGreeter(properties);
    }

}