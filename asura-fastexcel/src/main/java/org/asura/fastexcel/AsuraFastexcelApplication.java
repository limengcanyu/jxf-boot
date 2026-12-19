package org.asura.fastexcel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraFastexcelApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraFastexcelApplication.class, args);
    }

}
