package org.asura.custom.starter.autoconfigure;

import org.asura.custom.starter.service.AcmeService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Acme 自动配置。
 *
 * <p>三个约定：
 * <ul>
 *   <li>{@code @AutoConfiguration} 而不是 {@code @Configuration}：前者自带
 *       {@code proxyBeanMethods=false}、参与自动配置的排序与"自动配置后于普通配置"的语义；</li>
 *   <li>{@code @ConditionalOnProperty} 提供 {@code acme.enabled} 开关，且 {@code matchIfMissing}
 *       让"不配也能用"；</li>
 *   <li>{@code @ConditionalOnMissingBean} 让使用方可以用自己的 Bean 覆盖，而不是被迫接受。</li>
 * </ul>
 */
@AutoConfiguration
@EnableConfigurationProperties(AcmeProperties.class)
public class AcmeAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "acme", name = "enabled", havingValue = "true", matchIfMissing = true)
    public AcmeService acmeService(AcmeProperties properties) {
        return new AcmeService(properties);
    }
}
