package org.asura.ddd.structure.user.domain.repository;

import org.asura.ddd.structure.user.domain.model.User;

import java.util.Optional;

/**
 * 用户仓储接口。
 * <p>
 * 定义在领域层、实现在基础设施层：依赖方向永远是"基础设施 → 领域"，
 * 领域层因此不用认识 MyBatis-Plus，也不用认识表结构。
 */
public interface UserRepository {

    Optional<User> findById(String id);

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    /** 新增或更新（按 id 判断），返回持久化后的聚合。 */
    User save(User user);
}
