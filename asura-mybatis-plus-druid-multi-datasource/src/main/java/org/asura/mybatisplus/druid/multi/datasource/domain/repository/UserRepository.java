package org.asura.mybatisplus.druid.multi.datasource.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;

/**
 * 用户仓储。实现固定在用户库上，调用方不需要（也不能）自己切库。
 */
public interface UserRepository {

    Optional<User> findById(Long id);

    Optional<User> findByUsername(String username);

    List<User> findAll();

    /**
     * 下单计数 +1，返回受影响行数。
     */
    int incrementOrderCount(Long id);

    /**
     * 下单计数 -1，用于订单写入失败后的补偿。
     */
    int decrementOrderCount(Long id);
}
