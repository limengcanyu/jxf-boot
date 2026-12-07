package org.asura.rabbitmq;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * asura-rabbitmq：RabbitMQ 生产级用法示例。
 *
 * <p>启动类只负责启动。监听器、拓扑声明、发送逻辑都在各自包里——原模块把 6 个
 * {@code @RabbitListener} 写在启动类里，还有大段注释掉的代码，改一处要翻半个文件。</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraRabbitmqApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraRabbitmqApplication.class, args);
    }
}
