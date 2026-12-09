package org.asura.mybatisplus.sharding.jdbc.service;

import java.math.BigDecimal;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跨库事务的边界演示。
 *
 * <p>这里没有配 {@code transaction.type: XA}，用的是 ShardingSphere 的默认 LOCAL 事务：
 * 每个物理连接各开一个本地事务，ShardingSphere 在异常时挨个回滚。所以"同一段代码里写两个库、
 * 抛异常"看起来是原子的，但提交阶段是两个库先后 commit——真正的原子性要开 XA，代价是全链路 2PC。
 *
 * <p>写这个类是为了让读者自己在 IT 里看清楚：本地事务能兜住异常，兜不住"提交到一半进程没了"。
 */
@Service
public class ShardTransactionService {

    private static final Logger log = LoggerFactory.getLogger(ShardTransactionService.class);

    private final OrderRepository orderRepository;

    public ShardTransactionService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * 在同一个本地事务里往两个库各写一条（userId 1 → ds_1，userId 2 → ds_0），然后抛异常。
     * 调用方可以用 {@code ShardInspectionService} 观察两个库是不是都被回滚了。
     */
    @Transactional
    public void placeAcrossDatabasesThenFail(String orderNoA, Long userIdA, String orderNoB, Long userIdB) {
        orderRepository.save(Order.create(orderNoA, userIdA, new BigDecimal("10.00")));
        log.info("第一条已写入（userId={} → ds_{}）", userIdA, userIdA % 2);
        orderRepository.save(Order.create(orderNoB, userIdB, new BigDecimal("20.00")));
        log.info("第二条已写入（userId={} → ds_{}）", userIdB, userIdB % 2);
        throw new IllegalStateException("模拟业务失败：两个库的写入都应该被回滚");
    }
}
