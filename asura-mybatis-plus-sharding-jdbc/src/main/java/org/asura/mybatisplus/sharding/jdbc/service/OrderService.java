package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.sharding.jdbc.support.exception.ConflictException;
import org.asura.mybatisplus.sharding.jdbc.support.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 订单服务。
 *
 * <p>没写 {@code @Transactional}：所有操作都只碰一条逻辑表、且落点由分片键唯一决定时，
 * 单条 SQL 自带原子性，加事务只会让分片层多包一层本地事务。真正需要事务的跨库场景见
 * {@link ShardTransactionService}。
 */
@Service
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * 下单。单号查重是一次广播查询（单号不是分片键），命中即拒绝。
     */
    public Order place(CreateOrderCommand command) {
        orderRepository.findByOrderNo(command.orderNo()).ifPresent(existing -> {
            throw new ConflictException("订单号已存在：" + command.orderNo());
        });
        return orderRepository.save(Order.create(command.orderNo(), command.userId(), command.amount()));
    }

    public Order require(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("订单", id));
    }

    public List<Order> listByUser(Long userId) {
        return orderRepository.findByUserId(userId);
    }

    public PageResult<Order> page(long current, long size) {
        return orderRepository.page(current, size);
    }

    public long count() {
        return orderRepository.count();
    }

    /**
     * 取消订单。状态没有版本号，靠"已经是取消态就不再写"保证幂等。
     */
    public Order cancel(Long id) {
        Order current = require(id);
        if (current.isCancelled()) {
            return current;
        }
        orderRepository.updateStatus(id, OrderStatus.CANCELLED.name());
        return require(id);
    }
}
