package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.domain.repository.OrderRepository;
import org.asura.shardingsphere.infrastructure.persistence.converter.OrderConverter;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.OrderMapper;
import org.springframework.stereotype.Repository;

/**
 * 订单仓储实现。所有 SQL 都是 MP 生成的普通 SQL，分片改写交给 JDBC 层的逻辑数据源。
 */
@Repository
public class OrderRepositoryImpl implements OrderRepository {

    private final OrderMapper orderMapper;

    public OrderRepositoryImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
    public Order save(Order order) {
        OrderEntity entity = OrderConverter.toEntity(order);
        orderMapper.insert(entity);
        return OrderConverter.toDomain(entity);
    }

    @Override
    public Optional<Order> findById(Long id) {
        return Optional.ofNullable(OrderConverter.toDomain(orderMapper.selectById(id)));
    }

    @Override
    public Optional<Order> findByOrderNo(String orderNo) {
        List<OrderEntity> entities = orderMapper.selectList(
                Wrappers.<OrderEntity>lambdaQuery().eq(OrderEntity::getOrderNo, orderNo));
        return entities.stream().findFirst().map(OrderConverter::toDomain);
    }

    @Override
    public List<Order> findByUserId(Long userId) {
        return orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getUserId, userId)
                        .orderByDesc(OrderEntity::getOrderId))
                .stream().map(OrderConverter::toDomain).toList();
    }

    @Override
    public PageResult<Order> page(long current, long size) {
        Page<OrderEntity> page = orderMapper.selectPage(new Page<>(current, size),
                Wrappers.<OrderEntity>lambdaQuery().orderByDesc(OrderEntity::getOrderId));
        List<Order> records = page.getRecords().stream().map(OrderConverter::toDomain).toList();
        return new PageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public long count() {
        Long total = orderMapper.selectCount(null);
        return total == null ? 0L : total;
    }

    @Override
    public void updateStatus(Long id, OrderStatus status) {
        OrderEntity entity = new OrderEntity();
        entity.setStatus(status.name());
        orderMapper.update(entity, Wrappers.<OrderEntity>lambdaUpdate().eq(OrderEntity::getOrderId, id));
    }

    @Override
    public void deleteById(Long id) {
        orderMapper.deleteById(id);
    }
}
