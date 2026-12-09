package org.asura.database.infrastructure.jpa;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/**
 * JPA 实现：实体 + Spring Data 仓库。
 *
 * <p>{@code save} 无法区分"新增"和"更新"（不存在就 insert），所以这里的 update 先判存在再落库——
 * 这是 JPA 与 JDBC/jOOQ 在写操作上最容易被忽略的差异。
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
        jpaRepository.save(toEntity(user));
        return 1;
    }

    @Override
    public int update(User user) {
        if (!jpaRepository.existsById(user.id())) {
            return 0;
        }
        jpaRepository.save(toEntity(user));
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

    private static UserEntity toEntity(User user) {
        return new UserEntity(user.id(), user.name(), user.age(), user.email());
    }
}
