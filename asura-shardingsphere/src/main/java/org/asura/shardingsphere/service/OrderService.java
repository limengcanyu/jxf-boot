package org.asura.shardingsphere.service;

import java.util.List;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.domain.repository.OrderRepository;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
import org.asura.shardingsphere.exception.ConflictException;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 订单用例。
 *
 * <p>刻意不加 {@code @Transactional}：单条写入本身就是一次本地事务，
 * 加上反而掩盖"分片下的事务边界"这件事（见 README 第 5 节）。
 */
@Service
public class OrderService {

    /** 广播分页的单页上限：`/page` 没有分片键，会被打到所有物理表再归并，越大越容易把行全拉进内存。 */
    public static final long MAX_PAGE_SIZE = 200;

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public Order place(CreateOrderCommand command) {
        orderRepository.findByOrderNo(command.orderNo()).ifPresent(existing -> {
            throw new ConflictException("订单号已存在：" + command.orderNo());
        });
        return orderRepository.save(Order.create(command.orderNo(), command.userId(), command.amount()));
    }

    public Order require(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("订单不存在：" + id));
    }

    public List<Order> listByUser(Long userId) {
        return orderRepository.findByUserId(userId);
    }

    public PageResult<Order> page(long current, long size) {
        if (current < 1 || size < 1) {
            throw new IllegalArgumentException("页码与每页条数都必须为正");
        }
        if (size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size 不能超过 " + MAX_PAGE_SIZE + "，收到的是 " + size);
        }
        return orderRepository.page(current, size);
    }

    public long count() {
        return orderRepository.count();
    }

    public Order cancel(Long id) {
        Order cancelled = require(id).cancel();
        orderRepository.updateStatus(id, cancelled.status());
        return require(id);
    }

    public void delete(Long id) {
        require(id);
        orderRepository.deleteById(id);
    }
}
