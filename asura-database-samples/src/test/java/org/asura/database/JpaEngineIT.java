package org.asura.database;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Spring Data JPA 实现。{@code ddl-auto=validate} 顺便验证实体映射与 db/schema.sql 一致。
 */
@ActiveProfiles("jpa")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:it_jpa;MODE=MySQL;DB_CLOSE_DELAY=-1")
class JpaEngineIT extends AbstractUserRepositoryIT {
}
