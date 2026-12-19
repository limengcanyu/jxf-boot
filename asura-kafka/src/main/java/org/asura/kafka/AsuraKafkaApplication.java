package org.asura.kafka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 启动类只负责启动。
 *
 * <p>原模块让启动类实现 {@code CommandLineRunner}，启动即发消息并 {@code latch.await(60s)}：
 * broker 不在就卡住一分钟，启动失败原因还看不出来。示例发送一律走接口或测试。</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraKafkaApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraKafkaApplication.class, args);
    }
}
