package org.asura.database;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * JdbcClient 实现。独立 H2 库名：四个 profile 的上下文会在同一个 JVM 里共存。
 */
@ActiveProfiles("jdbc")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:it_jdbc;MODE=MySQL;DB_CLOSE_DELAY=-1")
class JdbcEngineIT extends AbstractUserRepositoryIT {
}
