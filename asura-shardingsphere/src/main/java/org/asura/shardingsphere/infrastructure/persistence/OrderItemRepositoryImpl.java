package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.shardingsphere.domain.OrderItem;
import org.asura.shardingsphere.domain.repository.OrderItemRepository;
import org.asura.shardingsphere.infrastructure.persistence.converter.OrderItemConverter;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderItemEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.OrderItemMapper;
import org.springframework.stereotype.Repository;

/**
 * 订单项仓储实现。
 */
@Repository
public class OrderItemRepositoryImpl implements OrderItemRepository {

    private final OrderItemMapper orderItemMapper;

    public OrderItemRepositoryImpl(OrderItemMapper orderItemMapper) {
        this.orderItemMapper = orderItemMapper;
    }

    @Override
    public OrderItem save(OrderItem item) {
        OrderItemEntity entity = OrderItemConverter.toEntity(item);
        orderItemMapper.insert(entity);
        return OrderItemConverter.toDomain(entity);
    }

    @Override
    public List<OrderItem> findByOrderId(Long orderId) {
        return orderItemMapper.selectList(Wrappers.<OrderItemEntity>lambdaQuery()
                        .eq(OrderItemEntity::getOrderId, orderId))
                .stream().map(OrderItemConverter::toDomain).toList();
    }

    @Override
    public long count() {
        Long total = orderItemMapper.selectCount(null);
        return total == null ? 0L : total;
    }
}
