package org.asura.mybatis.plus.domain.repository;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.service.dto.PageResult;

import java.util.Optional;

public interface UserRepository {

    User save(User user);

    Optional<User> findById(Long id);

    Optional<User> findByUsername(String username);

    PageResult<User> search(String keyword, UserStatus status, int page, int size);

    boolean deleteById(Long id);

    /** 联表分页：用户名 + 地址数量，走 XML 里的自定义 SQL。 */
    PageResult<UserSummary> searchSummaries(String keyword, int page, int size);

    /** 只读投影：不是实体，和表结构解耦。 */
    record UserSummary(Long id, String username, int age, long addressCount) {
    }
}
