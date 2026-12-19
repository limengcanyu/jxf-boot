package org.asura.redis.reactive;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraRedisReactiveApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraRedisReactiveApplication.class, args);
    }
}
