package org.asura.auto.configuration.app;

import org.asura.auto.configuration.other.OtherGreeter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * 示例启动类。
 *
 * <p>它只扫描 {@code org.asura.auto.configuration.app} 包，{@code other} 包在扫描范围之外——
 * 所以 {@link OtherGreeter} 能被装配上，唯一的可能是自动配置生效了。启动日志会把这件事打出来。</p>
 */
@SpringBootApplication
public class AsuraAutoConfigurationApplication {

    private static final Logger log = LoggerFactory.getLogger(AsuraAutoConfigurationApplication.class);

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(AsuraAutoConfigurationApplication.class, args);
        log.info("bean 总数 {}，OtherGreeter 是否由自动配置装配：{}",
                context.getBeanDefinitionCount(),
                context.getBeanProvider(OtherGreeter.class).getIfAvailable() != null);
    }

}