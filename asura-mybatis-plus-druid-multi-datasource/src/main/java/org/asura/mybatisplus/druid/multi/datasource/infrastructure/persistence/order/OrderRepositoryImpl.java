package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.OrderRepository;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.converter.OrderConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderItemEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.mapper.OrderItemMapper;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.mapper.OrderMapper;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepositoryImpl implements OrderRepository {

    private final OrderMapper orderMapper;

    private final OrderItemMapper orderItemMapper;

    private final OrderConverter converter;

    public OrderRepositoryImpl(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                               OrderConverter converter) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.converter = converter;
    }

    @Override
    public Order save(Order order) {
        OrderEntity entity = converter.toEntity(order);
        orderMapper.insert(entity);
        for (OrderItem item : order.items()) {
            orderItemMapper.insert(converter.toItemEntity(entity.getId(), item));
        }
        return converter.toDomain(entity, order.items());
    }

    @Override
    public Optional<Order> findById(Long id) {
        return Optional.ofNullable(orderMapper.selectById(id)).map(this::withItems);
    }

    @Override
    public Optional<Order> findByOrderNo(String orderNo) {
        return Optional.ofNullable(orderMapper.selectOne(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getOrderNo, orderNo)))
                .map(this::withItems);
    }

    @Override
    public List<Order> findAll() {
        return orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .orderByDesc(OrderEntity::getId))
                .stream()
                .map(this::withItems)
                .toList();
    }

    @Override
    public int updateStatus(Order order) {
        OrderEntity patch = new OrderEntity();
        patch.setId(order.id());
        patch.setStatus(order.status().name());
        // 带上版本号，拦截器会把它拼进 where 并把 version + 1
        patch.setVersion(order.version());
        return orderMapper.updateById(patch);
    }

    private Order withItems(OrderEntity entity) {
        List<OrderItem> items = orderItemMapper.selectList(Wrappers.<OrderItemEntity>lambdaQuery()
                        .eq(OrderItemEntity::getOrderId, entity.getId())
                        .orderByAsc(OrderItemEntity::getId))
                .stream()
                .map(converter::toItemDomain)
                .toList();
        return converter.toDomain(entity, items);
    }
}
