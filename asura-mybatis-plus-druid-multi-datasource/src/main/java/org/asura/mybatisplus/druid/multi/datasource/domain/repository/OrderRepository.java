package org.asura.mybatisplus.druid.multi.datasource.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;

public interface OrderRepository {

    /**
     * 写入订单头与订单行，必须在同一个本地事务里调用。
     */
    Order save(Order order);

    Optional<Order> findById(Long id);

    Optional<Order> findByOrderNo(String orderNo);

    List<Order> findAll();

    /**
     * 按乐观锁更新状态（只更新 status，version 由拦截器自增）。
     *
     * @return 受影响行数，0 表示版本冲突或订单不存在
     */
    int updateStatus(Order order);
}
