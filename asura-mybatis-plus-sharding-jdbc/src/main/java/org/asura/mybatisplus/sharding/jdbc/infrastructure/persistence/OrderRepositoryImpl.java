package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.converter.OrderConverter;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.mapper.OrderMapper;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepositoryImpl implements OrderRepository {

    private final OrderMapper orderMapper;

    private final OrderConverter converter;

    public OrderRepositoryImpl(OrderMapper orderMapper, OrderConverter converter) {
        this.orderMapper = orderMapper;
        this.converter = converter;
    }

    @Override
    public Order save(Order order) {
        OrderEntity entity = converter.toEntity(order);
        orderMapper.insert(entity);
        return converter.toDomain(entity);
    }

    @Override
    public Optional<Order> findById(Long id) {
        return Optional.ofNullable(orderMapper.selectById(id)).map(converter::toDomain);
    }

    @Override
    public Optional<Order> findByOrderNo(String orderNo) {
        return Optional.ofNullable(orderMapper.selectOne(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getOrderNo, orderNo)))
                .map(converter::toDomain);
    }

    @Override
    public List<Order> findByUserId(Long userId) {
        return orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getUserId, userId)
                        .orderByAsc(OrderEntity::getId))
                .stream()
                .map(converter::toDomain)
                .toList();
    }

    @Override
    public List<Order> findAll() {
        return orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .orderByAsc(OrderEntity::getId))
                .stream()
                .map(converter::toDomain)
                .toList();
    }

    @Override
    public PageResult<Order> page(long current, long size) {
        // 分页交给分页插件 + 分片层改写；total 由分片层对每个物理表的结果归并得到
        IPage<OrderEntity> page = orderMapper.selectPage(new Page<>(current, size),
                Wrappers.<OrderEntity>lambdaQuery().orderByAsc(OrderEntity::getId));
        return new PageResult<>(page.getRecords().stream().map(converter::toDomain).toList(),
                page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public long count() {
        Long total = orderMapper.selectCount(null);
        return total == null ? 0 : total;
    }

    @Override
    public int updateStatus(Long id, String status) {
        OrderEntity patch = new OrderEntity();
        patch.setId(id);
        patch.setStatus(status);
        return orderMapper.updateById(patch);
    }
}
