package org.asura.database.infrastructure.jooq;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.table;

/**
 * jOOQ 实现：SQL 由 Java 代码拼出来，但仍是类型安全的 DSL，不是字符串拼接。
 *
 * <p>这里没有跑 jOOQ 代码生成（那需要额外插件 + 连库），而是用 {@code DSL.table/field} 手写元数据。
 * 真实项目里应该由代码生成产出 {@code SYS_USER} 表与字段常量，那时 SQL 写错是编译期报错，不是运行期。
 */
@Repository
@Profile("jooq")
public class JooqUserRepository implements UserRepository {

    private static final Table<Record> USER = table("sys_user");

    private static final Field<Long> ID = field("id", Long.class);

    private static final Field<String> NAME = field("name", String.class);

    private static final Field<Integer> AGE = field("age", Integer.class);

    private static final Field<String> EMAIL = field("email", String.class);

    private final DSLContext dsl;

    public JooqUserRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public List<User> findAll() {
        return dsl.select(ID, NAME, AGE, EMAIL).from(USER).orderBy(ID).fetch(JooqUserRepository::mapRecord);
    }

    @Override
    public Optional<User> findById(Long id) {
        return dsl.select(ID, NAME, AGE, EMAIL).from(USER).where(ID.eq(id))
                .fetchOptional(JooqUserRepository::mapRecord);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return dsl.select(ID, NAME, AGE, EMAIL).from(USER).where(EMAIL.eq(email))
                .fetchOptional(JooqUserRepository::mapRecord);
    }

    @Override
    public int insert(User user) {
        return dsl.insertInto(USER, ID, NAME, AGE, EMAIL)
                .values(user.id(), user.name(), user.age(), user.email())
                .execute();
    }

    @Override
    public int update(User user) {
        return dsl.update(USER)
                .set(NAME, user.name())
                .set(AGE, user.age())
                .set(EMAIL, user.email())
                .where(ID.eq(user.id()))
                .execute();
    }

    @Override
    public int deleteById(Long id) {
        return dsl.deleteFrom(USER).where(ID.eq(id)).execute();
    }

    @Override
    public long count() {
        return dsl.fetchCount(USER);
    }

    private static User mapRecord(Record record) {
        return new User(record.get(ID), record.get(NAME), record.get(AGE), record.get(EMAIL));
    }
}
