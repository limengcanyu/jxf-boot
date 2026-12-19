package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.UseDataSource;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.OrderRepository;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.druid.multi.datasource.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单服务，全部方法跑在订单库上。订单头与订单行同库，一个本地事务足够。
 */
@Service
public class OrderService {

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @UseDataSource(Database.ORDER)
    public List<Order> findAll() {
        return orderRepository.findAll();
    }

    @UseDataSource(Database.ORDER)
    public Order require(Long id) {
        return loadOrThrow(id);
    }

    /**
     * 写入订单头与订单行。{@code order_no} 有唯一索引，重复时由数据库抛异常，
     * 调用方（{@link OrderPlacementService}）负责补偿跨库的副作用。
     */
    @UseDataSource(Database.ORDER)
    @Transactional
    public Order create(CreateOrderCommand command) {
        if (orderRepository.findByOrderNo(command.orderNo()).isPresent()) {
            throw new ConflictException("订单号已存在：" + command.orderNo());
        }
        try {
            return orderRepository.save(Order.create(command.orderNo(), command.userId(),
                    command.companyId(), command.items()));
        } catch (DuplicateKeyException e) {
            // 预检查只挡住先到的那一个：两个请求同时通过预检查时，真正兜底的是 uk_t_order_order_no。
            // 不翻译的话这里冒出去的是 DuplicateKeyException，上层会当 500 返回，调用方会重试。
            throw new ConflictException("订单号已存在：" + command.orderNo());
        }
    }

    /**
     * 取消订单。用乐观锁更新，返回的最新订单以数据库为准。
     */
    @UseDataSource(Database.ORDER)
    @Transactional
    public Order cancel(Long id) {
        Order current = loadOrThrow(id);
        if (current.isCancelled()) {
            return current;
        }
        Order cancelled = current.cancel();
        if (orderRepository.updateStatus(cancelled) == 0) {
            throw new ConflictException("订单 " + id + " 已被并发修改，请重试");
        }
        return loadOrThrow(id);
    }

    /**
     * 只读加载，<b>故意不带</b> {@code @UseDataSource}：它只被已经切到订单库的公开方法调用。
     *
     * <p>{@code cancel()} 里原先写的是 {@code this.require(id)}——自调用不过代理，
     * 注解根本不生效，现在能跑对纯粹是因为外层 {@code cancel} 自己也切了库。
     * 把"内层不再切库"写成私有方法，谁哪天去掉 {@code cancel} 的注解，就不会以为内层还能兜住。
     */
    private Order loadOrThrow(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("订单", id));
    }
}
