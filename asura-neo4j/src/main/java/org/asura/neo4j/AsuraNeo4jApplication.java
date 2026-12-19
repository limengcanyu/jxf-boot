package org.asura.neo4j;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@SpringBootApplication
@EnableTransactionManagement
// 原来的包名写的是作者旧项目的 com.spring.boot.*，实体和 Repository 一个都扫不到，
// 所以 CityRepository 永远不是 bean。改成当前包即可，主类就在 org.asura.neo4j 下。
@EnableNeo4jRepositories(basePackages = "org.asura.neo4j.repository")
public class AsuraNeo4jApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraNeo4jApplication.class, args);
    }

}
