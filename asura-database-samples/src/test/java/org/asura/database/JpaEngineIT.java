package org.asura.database;

import org.asura.database.testsupport.AbstractDatabaseIT;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Spring Data JPA 实现。{@code ddl-auto=validate} 顺便验证实体映射与 db/schema.sql 一致。
 */
@ActiveProfiles("jpa")
class JpaEngineIT extends AbstractUserRepositoryIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerJdbc(registry, "it_jpa");
    }

}
