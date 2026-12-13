package org.asura.database;

import org.asura.database.testsupport.AbstractDatabaseIT;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * jOOQ 实现：DSL 拼出来的 SQL 与实际执行的 SQL 一致（方言由 DataSource 自动探测，MySQL 上生成反引号）。
 */
@ActiveProfiles("jooq")
class JooqEngineIT extends AbstractUserRepositoryIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerJdbc(registry, "it_jooq");
    }

}
