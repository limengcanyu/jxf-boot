package org.asura.hutool;

import org.asura.hutool.config.HutoolProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(HutoolProperties.class)
public class AsuraHutoolApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraHutoolApplication.class, args);
    }

}
