package org.asura.graphql;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 书库 GraphQL 服务：schema 驱动、批量加载、错误扩展码。 */
@SpringBootApplication
public class AsuraGraphqlApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraGraphqlApplication.class, args);
    }
}
