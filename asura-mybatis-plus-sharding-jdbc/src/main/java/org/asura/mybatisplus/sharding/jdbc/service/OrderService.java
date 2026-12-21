package org.asura.mybatisplus.sharding.jdbc.service;

import java.util.List;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.sharding.jdbc.exception.ConflictException;
import org.asura.mybatisplus.sharding.jdbc.exception.ResourceNotFoundException;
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

    /** 广播分页的单页上限：越大越容易把 4 张物理表的行同时拉进内存。 */
    public static final long MAX_PAGE_SIZE = 200;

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
        if (id == null || id <= 0) {
            // 分表键是 order_id：负数/0 会被 ShardingSphere 拼成 t_order_-1，
            // 报 "No sharding table route info" 变成 500。这其实是路径参数写错，400 才准确。
            throw new IllegalArgumentException("订单 id 必须为正数，收到的是 " + id);
        }
        return orderRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("订单", id));
    }

    public List<Order> listByUser(Long userId) {
        if (userId == null || userId <= 0) {
            // 分库键是 user_id：负数会被拼成 ds_-1，ShardingSphere 报
            // "No sharding database route info" 并被翻成 DataIntegrityViolationException → 500
            throw new IllegalArgumentException("userId 必须为正数，它是分库键，收到的是 " + userId);
        }
        return orderRepository.findByUserId(userId);
    }

    /**
     * 无分片键的分页查询。
     *
     * <p>这个查询会被分片层广播到 <b>所有</b> 物理库表再归并，`size` 不设上限等于让一次 HTTP
     * 请求把四张表的数据全拉进内存（先是各库的 limit，再是归并排序）。所以上限挡在仓储之前：
     * 超限直接 400，别等 SQL 发出去才发现撑不住。</p>
     */
    public PageResult<Order> page(long current, long size) {
        if (size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size 不能超过 " + MAX_PAGE_SIZE + "，收到的是 " + size);
        }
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
