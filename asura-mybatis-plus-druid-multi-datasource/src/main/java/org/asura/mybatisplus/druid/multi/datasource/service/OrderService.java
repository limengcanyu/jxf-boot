package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.UseDataSource;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.OrderRepository;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.druid.multi.datasource.support.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.support.exception.ResourceNotFoundException;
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
        return orderRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("订单", id));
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
        return orderRepository.save(Order.create(command.orderNo(), command.userId(),
                command.companyId(), command.items()));
    }

    /**
     * 取消订单。用乐观锁更新，返回的最新订单以数据库为准。
     */
    @UseDataSource(Database.ORDER)
    @Transactional
    public Order cancel(Long id) {
        Order current = require(id);
        if (current.isCancelled()) {
            return current;
        }
        Order cancelled = current.cancel();
        if (orderRepository.updateStatus(cancelled) == 0) {
            throw new ConflictException("订单 " + id + " 已被并发修改，请重试");
        }
        return require(id);
    }
}
