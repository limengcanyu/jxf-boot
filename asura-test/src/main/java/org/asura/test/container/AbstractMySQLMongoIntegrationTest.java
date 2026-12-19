package org.asura.test.container;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * MySQL + MongoDB 双容器测试基类，给需要跨库事务的模块用。
 *
 * <p>Java 单继承，{@link AbstractMySQLIntegrationTest} 与 {@link AbstractMongoIntegrationTest}
 * 没法同时继承。这里继承前者复用 MySQL 容器与 {@code spring.datasource.*} 注入，
 * 再通过 {@link AbstractMongoIntegrationTest#mongo()} 触发后者的类初始化拉起 Mongo 容器，
 * 注册 {@code spring.mongodb.uri}。两个 {@code @DynamicPropertySource} 方法名不同，可以共存。
 *
 * <p>Mongo 是副本集模式，跨库事务才能生效。
 */
public abstract class AbstractMySQLMongoIntegrationTest extends AbstractMySQLIntegrationTest {

    private static final String MONGO_DATABASE = "asura_test";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> {
            var container = AbstractMongoIntegrationTest.mongo();
            return ContainerSupport.valueOr(container,
                    () -> container.getReplicaSetUrl(MONGO_DATABASE),
                    "mongodb://127.0.0.1:27017/" + MONGO_DATABASE);
        });
    }
}
