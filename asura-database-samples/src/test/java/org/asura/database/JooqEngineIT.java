package org.asura.database;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * jOOQ 实现：DSL 拼出来的 SQL 与实际执行的 SQL 一致。
 */
@ActiveProfiles("jooq")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:it_jooq;MODE=MySQL;DB_CLOSE_DELAY=-1")
class JooqEngineIT extends AbstractUserRepositoryIT {
}
