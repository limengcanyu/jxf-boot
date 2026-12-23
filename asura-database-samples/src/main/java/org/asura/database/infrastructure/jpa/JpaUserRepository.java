package org.asura.database.infrastructure.jpa;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/**
 * JPA 实现：实体 + Spring Data 仓库。
 *
 * <p>{@code save} 无法区分"新增"和"更新"：主键非空就当已存在，走 {@code merge}，
 * 于是"插入一条主键重复的记录"会静默 UPDATE 掉别人的行。所以两个写方法都显式告诉实体自己是新增还是更新
 * （{@link UserEntity#isNew()}），{@code insert} 走真正的 INSERT、冲突交给数据库抛，
 * {@code update} 才走 {@code merge}。这是 JPA 与 JDBC/jOOQ/r2dbc 在写操作上最容易被忽略的差异。
 */
@Repository
@Profile("jpa")
public class JpaUserRepository implements UserRepository {

    private final UserJpaRepository jpaRepository;

    public JpaUserRepository(UserJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public List<User> findAll() {
        return jpaRepository.findAll(Sort.by("id")).stream().map(JpaUserRepository::toDomain).toList();
    }

    @Override
    public Optional<User> findById(Long id) {
        return jpaRepository.findById(id).map(JpaUserRepository::toDomain);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return jpaRepository.findByEmail(email).map(JpaUserRepository::toDomain);
    }

    @Override
    public int insert(User user) {
        // isNew=true → persist（真 INSERT）。主键重复时数据库抛 1062；以前这里走 merge，
        // 会安静地把已有行改成这次的值并返回 1。
        try {
            jpaRepository.saveAndFlush(toEntity(user, true));
        } catch (DataIntegrityViolationException exception) {
            throw uniqueKeyOr(exception);
        }
        return 1;
    }

    @Override
    public int update(User user) {
        if (!jpaRepository.existsById(user.id())) {
            return 0;
        }
        try {
            jpaRepository.saveAndFlush(toEntity(user, false));
        } catch (DataIntegrityViolationException exception) {
            // 服务层已经查过一次邮箱，这里兜的是"两个请求同时改成同一个邮箱"的并发窗口：
            // Hibernate 只抛父类 DataIntegrityViolationException，不细分 1062 的话这条路径回 400
            // 「长度超出或违反约束」，与 JDBC/jOOQ/r2dbc 的 409 不一致。
            throw uniqueKeyOr(exception);
        }
        return 1;
    }

    @Override
    public int deleteById(Long id) {
        if (!jpaRepository.existsById(id)) {
            return 0;
        }
        jpaRepository.deleteById(id);
        return 1;
    }

    @Override
    public long count() {
        return jpaRepository.count();
    }

    private static User toDomain(UserEntity entity) {
        return new User(entity.getId(), entity.getName(), entity.getAge(), entity.getEmail());
    }

    /**
     * Hibernate 的约束违反在 JPA 这条路上不会被细分成 {@link DuplicateKeyException}，
     * 一律是父类 {@code DataIntegrityViolationException}——而 handler 对父类是 400（"字段值不合法"）、
     * 对子类是 409（"email 已存在"）。于是同一个主键冲突，JDBC/jOOQ/r2dbc 回 409，
     * JPA 回 400，调用方看到的是"你给的字段不合法"，实际是"这条记录已经存在"。
     * <p>
     * 这里按 MySQL 的 errorCode 1062（ER_DUP_ENTRY）细分：是重复键就转成 {@link DuplicateKeyException}，
     * 其它完整性错误（22001 超长、非空）原样抛出，继续走 400。别改成"全部转 409"——
     * 那会让 31 个字符的姓名被告知"邮箱重复"，正是 README 第 4 条记录的那个坑。
     */
    private static RuntimeException uniqueKeyOr(DataIntegrityViolationException exception) {
        if (exception.getMostSpecificCause() instanceof java.sql.SQLException sql) {
            if (sql.getErrorCode() == 1062) {
                return new DuplicateKeyException("唯一键冲突：" + sql.getMessage(), exception);
            }
        }
        return exception;
    }

    private static UserEntity toEntity(User user, boolean isNew) {
        return new UserEntity(user.id(), user.name(), user.age(), user.email(), isNew);
    }
}
