package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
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
 * {@code Table "t_user" not found}。建表走 {@code CREATE TABLE IF NOT EXISTS}，
 * 种子逐条容忍唯一键冲突，所以重复调用、多实例同时冷启动都没有副作用。
 */
@Component
public class TenantSchema {

    private static final Logger log = LoggerFactory.getLogger(TenantSchema.class);

    private static final String SEED_SQL =
            "INSERT INTO t_user (username, display_name, tenant_tag, created_at) VALUES (?, ?, ?, ?)";

    public void initialize(DataSource dataSource, String tenantKey) {
        ResourceDatabasePopulator populator =
                new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql"));
        DatabasePopulatorUtils.execute(populator, dataSource);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        // COUNT(*) 永远有值，不要再写 existing != null：那是个永远走不到的分支
        long existing = jdbc.queryForObject("SELECT COUNT(*) FROM t_user", Long.class);
        if (existing > 0) {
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
        seeds.forEach(seed -> insertSeed(jdbc, tenantKey, seed, now));
    }

    /**
     * 灌一条种子，撞唯一键就当已灌过。
     *
     * <p>“先数一遍再插”不是原子的：两个应用实例同时冷启动时都会数到 0，然后抢着插同一批种子，
     * 后到的那一个撞 {@code uk_t_user_username} 抛 {@code DuplicateKeyException}，
     * 而它是在 {@code ApplicationRunner} 里跑的——整个实例启动失败。
     * 数据库唯一键才是并发下的真正判据，让后到的一方安静跳过即可。
     */
    private void insertSeed(JdbcTemplate jdbc, String tenantKey, String[] seed, Timestamp now) {
        try {
            jdbc.update(SEED_SQL, seed[0], seed[1], tenantKey, now);
        } catch (DuplicateKeyException e) {
            log.debug("种子已存在，跳过：{} / {}", tenantKey, seed[0]);
        }
    }
}
