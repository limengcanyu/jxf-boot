package org.asura.mybatisplus.druid.dynamic.datasource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraDruidDynamicDatasourceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraDruidDynamicDatasourceApplication.class, args);
    }
}
