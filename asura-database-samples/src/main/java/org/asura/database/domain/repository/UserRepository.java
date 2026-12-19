package org.asura.database.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;

/**
 * 阻塞式仓储契约。JDBC / JPA / jOOQ 三套实现共用这一份接口，切 profile 换实现，接口不变。
 *
 * <p>写操作返回受影响行数而不是实体：这一层不猜"记录不存在该怎么办"，交给领域服务判断。
 */
public interface UserRepository {

    List<User> findAll();

    Optional<User> findById(Long id);

    Optional<User> findByEmail(String email);

    int insert(User user);

    int update(User user);

    int deleteById(Long id);

    long count();
}
