package org.asura.database;

import org.asura.database.testsupport.AbstractDatabaseIT;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * JdbcClient 实现。独立 MySQL 库名：四个 profile 的上下文会在同一个 JVM 里共存。
 */
@ActiveProfiles("jdbc")
class JdbcEngineIT extends AbstractUserRepositoryIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerJdbc(registry, "it_jdbc");
    }

}
