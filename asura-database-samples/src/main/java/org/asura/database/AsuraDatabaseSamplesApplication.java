package org.asura.database;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 数据库访问示例统一入口，通过 profile 切换目标数据源：
 * <pre>
 *   java -jar asura-database-samples.jar --spring.profiles.active=jdbc
 * </pre>
 * 默认 profile 为 jdbc（内嵌 H2），其余 profile 见 application-*.properties / application-r2dbc.yml。
 */
@SpringBootApplication
public class AsuraDatabaseSamplesApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraDatabaseSamplesApplication.class, args);
    }

}