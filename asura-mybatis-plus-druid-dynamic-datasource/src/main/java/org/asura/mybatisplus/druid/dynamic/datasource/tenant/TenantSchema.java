package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 给一个库建表并灌种子。
 * <p>
 * 新租户开库必须走这里，否则 {@code addDataSource} 之后第一条 SQL 就是
 * {@code Table "t_user" not found}。建表和种子都幂等，启动时对已有库重复调用没有副作用。
 */
@Component
public class TenantSchema {

    private static final String SEED_SQL =
            "INSERT INTO t_user (username, display_name, tenant_tag, created_at) VALUES (?, ?, ?, ?)";

    public void initialize(DataSource dataSource, String tenantKey) {
        ResourceDatabasePopulator populator =
                new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql"));
        DatabasePopulatorUtils.execute(populator, dataSource);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Long existing = jdbc.queryForObject("SELECT COUNT(*) FROM t_user", Long.class);
        if (existing != null && existing > 0) {
            return;
        }

        // 注意 List.<String[]>of(...)：写成 List.of(new String[]{...}) 会被当成 varargs 推成 List<String>
        List<String[]> seeds = switch (tenantKey) {
            case "platform" -> List.<String[]>of(new String[]{"admin", "平台管理员"},
                    new String[]{"ops", "平台运维"});
            case "tenant_a" -> List.<String[]>of(new String[]{"alice", "爱丽丝"},
                    new String[]{"bob", "鲍勃"}, new String[]{"carol", "卡罗尔"});
            case "tenant_b" -> List.<String[]>of(new String[]{"dave", "戴夫"});
            default -> List.<String[]>of(new String[]{"owner", tenantKey + " 管理员"});
        };
        Timestamp now = Timestamp.from(Instant.now());
        seeds.forEach(seed -> jdbc.update(SEED_SQL, seed[0], seed[1], tenantKey, now));
    }
}
