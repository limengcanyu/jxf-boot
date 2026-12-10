package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * MongoDB 容器测试基类（<b>副本集模式</b>）。
 *
 * <p>为什么必须是副本集：MongoDB 的 multi-document 事务只在副本集/分片集群上可用，
 * 单节点 standalone 调用 {@code @Transactional} 会直接报
 * "Transaction numbers are only allowed on a replica set member or mongos"。
 * 所以这里用 {@link MongoDBContainer#withReplicaSet()} 起一个单节点副本集（rs0）。</p>
 *
 * <p>容器是 JVM 级单例，Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 *
 * <p><b>Boot 4 变更</b>：Mongo 配置前缀从 {@code spring.data.mongodb.*} 改为 {@code spring.mongodb.*}，
 * 用旧 key 不会报错，只会静默连到默认的 localhost:27017。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractMongoIntegrationTest {

    /** 测试库名，避免与业务库混淆。 */
    protected static final String DATABASE = "asura_test";

    private static final MongoDBContainer MONGO = startContainer();

    private static final Logger log = LoggerFactory.getLogger(AbstractMongoIntegrationTest.class);

    private static MongoDBContainer startContainer() {
        try {
            MongoDBContainer container = new MongoDBContainer(DockerImageName.parse("mongo:7"))
                    .withReplicaSet();
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MongoDB 容器启动失败，测试将连接本地 27017", e);
            return null;
        }
    }

    /** 供需要同时连 MySQL 与 MongoDB 的组合基类复用；容器已在类初始化时启动。 */
    protected static MongoDBContainer mongo() {
        return MONGO;
    }

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri",
                () -> MONGO == null
                        ? "mongodb://127.0.0.1:27017/" + DATABASE
                        : MONGO.getReplicaSetUrl(DATABASE));
    }
}