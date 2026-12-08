package org.asura.liteflow;

import org.asura.liteflow.config.PaymentProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(PaymentProperties.class)
public class AsuraLiteflowApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraLiteflowApplication.class, args);
    }
}
