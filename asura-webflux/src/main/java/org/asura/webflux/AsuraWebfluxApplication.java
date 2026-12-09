package org.asura.webflux;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraWebfluxApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraWebfluxApplication.class, args);
    }
}
