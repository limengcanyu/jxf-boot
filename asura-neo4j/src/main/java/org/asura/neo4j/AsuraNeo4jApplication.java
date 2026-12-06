package org.asura.neo4j;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@EntityScan(basePackages = "com.spring.boot.neo4j.entity")
@EnableNeo4jRepositories(basePackages = "com.spring.boot.data.neo4j.repository")
@EnableTransactionManagement
@SpringBootApplication
public class AsuraNeo4jApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraNeo4jApplication.class, args);
    }

}
