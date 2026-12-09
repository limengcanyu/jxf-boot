package org.asura.database.infrastructure.jpa;

import java.util.Optional;

import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA 仓库：方法名即查询，不用写实现。
 */
@Profile("jpa")
public interface UserJpaRepository extends JpaRepository<UserEntity, Long> {

    Optional<UserEntity> findByEmail(String email);
}
