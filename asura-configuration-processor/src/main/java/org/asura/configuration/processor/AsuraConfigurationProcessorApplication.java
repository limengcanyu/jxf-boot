package org.asura.configuration.processor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.asura.configuration.processor.config.AsyncTaskProperties;
import org.asura.configuration.processor.config.ProcessorProperties;

/**
 * 示例启动类。
 *
 * <p>属性类用 {@code @EnableConfigurationProperties} 显式注册，而不是在属性类上打
 * {@code @Configuration} + {@code @ConfigurationProperties}——后者会让配置类提前实例化，
 * 绑定发生在它被用来解析 {@code @Bean} 之后，属于能跑但不该依赖的时序。</p>
 */
@SpringBootApplication
@EnableConfigurationProperties({ProcessorProperties.class, AsyncTaskProperties.class})
public class AsuraConfigurationProcessorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraConfigurationProcessorApplication.class, args);
    }

}