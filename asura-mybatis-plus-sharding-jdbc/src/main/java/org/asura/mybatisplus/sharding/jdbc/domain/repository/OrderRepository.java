package org.asura.mybatisplus.sharding.jdbc.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;

public interface OrderRepository {

    /**
     * 写入订单。主键由分片层的雪花算法生成并回填到返回的对象上。
     */
    Order save(Order order);

    /**
     * 按主键查。主键含分表键，但仍缺分库键，所以会落到两个库。
     */
    Optional<Order> findById(Long id);

    /**
     * 按单号查。单号不是分片键，这条查询会广播到全部物理表。
     */
    Optional<Order> findByOrderNo(String orderNo);

    /**
     * 按用户查。用户 ID 是分库键，可以精确定位到一个库。
     */
    List<Order> findByUserId(Long userId);

    List<Order> findAll();

    PageResult<Order> page(long current, long size);

    long count();

    /**
     * 只更新状态列。
     *
     * @return 受影响行数，0 表示订单不存在
     */
    int updateStatus(Long id, String status);
}
