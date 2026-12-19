package org.asura.database.infrastructure.jooq;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.asura.database.domain.User;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.tools.jdbc.MockConnection;
import org.jooq.tools.jdbc.MockDataProvider;
import org.jooq.tools.jdbc.MockExecuteContext;
import org.jooq.tools.jdbc.MockResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * jOOQ 仓储：用 jOOQ 自带的 {@link MockConnection} 接住 DSL 生成的 SQL，
 * 断言"生成了什么语句、按什么条件、影响几行"，不需要真库。
 */
class JooqUserRepositoryTest {

    private InMemoryProvider provider;

    private JooqUserRepository repository;

    @BeforeEach
    void setUp() {
        provider = new InMemoryProvider();
        provider.rows.put(1L, user(1L));
        provider.rows.put(2L, user(2L));
        repository = new JooqUserRepository(DSL.using(new MockConnection(provider), SQLDialect.MYSQL));
    }

    @Test
    void findAllOrdersById() {
        assertThat(repository.findAll()).extracting(User::id).containsExactly(1L, 2L);
        assertThat(provider.lastSql).contains("order by").contains("id");
    }

    @Test
    void findByIdHitsAndMisses() {
        assertThat(repository.findById(2L)).contains(user(2L));
        assertThat(repository.findById(9L)).isEmpty();
    }

    @Test
    void findByEmailHitsAndMisses() {
        assertThat(repository.findByEmail("u2@example.com")).contains(user(2L));
        assertThat(repository.findByEmail("none@example.com")).isEmpty();
    }

    @Test
    void insertStoresRow() {
        assertThat(repository.insert(user(3L))).isEqualTo(1);
        assertThat(provider.rows).containsKey(3L);
    }

    @Test
    void updateOnlyAffectsExistingRow() {
        User changed = new User(1L, "改名", 31, "u1@example.com");

        assertThat(repository.update(changed)).isEqualTo(1);
        assertThat(provider.rows.get(1L).name()).isEqualTo("改名");
        assertThat(repository.update(user(9L))).isZero();
    }

    @Test
    void deleteOnlyAffectsExistingRow() {
        assertThat(repository.deleteById(2L)).isEqualTo(1);
        assertThat(repository.deleteById(2L)).isZero();
    }

    @Test
    void countReadsFetchCount() {
        assertThat(repository.count()).isEqualTo(2L);
        assertThat(provider.lastSql).contains("count(");
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }

    /**
     * 只认本仓储会发的六条语句：按 where 的列名区分，够用且不依赖 H2/MySQL 方言细节。
     */
    private static final class InMemoryProvider implements MockDataProvider {

        private static final DSLContext DDL = DSL.using(SQLDialect.MYSQL);

        private static final Field<Long> ID = DSL.field("id", Long.class);

        private static final Field<String> NAME = DSL.field("name", String.class);

        private static final Field<Integer> AGE = DSL.field("age", Integer.class);

        private static final Field<String> EMAIL = DSL.field("email", String.class);

        private static final Field<Integer> COUNT = DSL.field("count", Integer.class);

        private final Map<Long, User> rows = new LinkedHashMap<>();

        private String lastSql = "";

        @Override
        @SuppressWarnings({"rawtypes", "unchecked"})
        public MockResult[] execute(MockExecuteContext context) {
            String sql = context.sql().toLowerCase(Locale.ROOT);
            lastSql = sql;
            Object[] bindings = context.bindings();

            if (sql.startsWith("select count(")) {
                Record record = DDL.newRecord(COUNT);
                record.set(COUNT, rows.size());
                Result result = DDL.newResult(COUNT);
                result.add(record);
                return new MockResult[] {new MockResult(result.size(), result)};
            }
            if (sql.startsWith("select")) {
                Result result = DDL.newResult(ID, NAME, AGE, EMAIL);
                rows.values().stream().filter(row -> matches(sql, bindings, row)).forEach(row -> {
                    Record record = DDL.newRecord(ID, NAME, AGE, EMAIL);
                    record.set(ID, row.id());
                    record.set(NAME, row.name());
                    record.set(AGE, row.age());
                    record.set(EMAIL, row.email());
                    result.add(record);
                });
                return new MockResult[] {new MockResult(result.size(), result)};
            }
            if (sql.startsWith("insert")) {
                rows.put((Long) bindings[0],
                        new User((Long) bindings[0], (String) bindings[1], (Integer) bindings[2], (String) bindings[3]));
                return new MockResult[] {new MockResult(1, null)};
            }
            if (sql.startsWith("update")) {
                Long id = (Long) bindings[3];
                if (!rows.containsKey(id)) {
                    return new MockResult[] {new MockResult(0, null)};
                }
                rows.put(id, new User(id, (String) bindings[0], (Integer) bindings[1], (String) bindings[2]));
                return new MockResult[] {new MockResult(1, null)};
            }
            if (sql.startsWith("delete")) {
                return new MockResult[] {new MockResult(rows.remove((Long) bindings[0]) == null ? 0 : 1, null)};
            }
            return new MockResult[] {new MockResult(0, null)};
        }

        private static boolean matches(String sql, Object[] bindings, User row) {
            if (bindings.length == 0) {
                return true;
            }
            if (sql.contains("email =")) {
                return row.email().equals(bindings[0]);
            }
            return row.id().equals(bindings[0]);
        }
    }
}
