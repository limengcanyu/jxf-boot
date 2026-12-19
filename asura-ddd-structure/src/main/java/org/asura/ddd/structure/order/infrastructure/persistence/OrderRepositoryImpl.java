package org.asura.ddd.structure.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.repository.OrderRepository;
import org.asura.ddd.structure.order.infrastructure.persistence.converter.OrderConverter;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 订单仓储实现。
 * <p>
 * 两个细节值得照抄：
 * <ol>
 *   <li>更新时按乐观锁判断影响行数，被别人改过就 409，不做"最后写入者赢"。</li>
 *   <li>分页查询用一次 {@code IN} 把整页的订单行取回来，而不是逐单查一次（N+1）。</li>
 * </ol>
 */
@Repository
public class OrderRepositoryImpl implements OrderRepository {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;

    public OrderRepositoryImpl(OrderMapper orderMapper, OrderItemMapper orderItemMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
    }

    @Override
    public Optional<Order> findById(String id) {
        OrderEntity entity = orderMapper.selectById(id);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(OrderConverter.toDomain(entity, itemsOf(id)));
    }

    @Override
    public Order save(Order order) {
        OrderEntity existing = orderMapper.selectById(order.id());
        if (existing == null) {
            orderMapper.insert(OrderConverter.toNewEntity(order));
            // 订单行只在下单时写一次。原先这里是"每次 save 都 delete 再全量 insert"，
            // 于是每次状态流转（confirm/pay/ship/complete）都白白重写一遍明细：
            // 写放大不说，还会让订单行短暂消失——审计、CDC 订阅方都会看到一次"明细被删了"。
            order.items().forEach(item -> orderItemMapper.insert(OrderConverter.toItemEntity(order.id(), item)));
            return order;
        }
        OrderConverter.copy(order, existing);
        if (orderMapper.updateById(existing) == 0) {
            throw new ConflictException("订单已被并发修改，请重试：" + order.id());
        }
        return order;
    }

    @Override
    public PageResult<Order> search(String userId, OrderStatus status, int page, int size) {
        LambdaQueryWrapper<OrderEntity> query = Wrappers.<OrderEntity>lambdaQuery()
                .eq(userId != null && !userId.isBlank(), OrderEntity::getUserId, userId)
                .eq(status != null, OrderEntity::getStatus, status == null ? null : status.name())
                .orderByDesc(OrderEntity::getCreatedAt);

        Page<OrderEntity> request = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200));
        Page<OrderEntity> result = orderMapper.selectPage(request, query);

        Map<String, List<OrderItemEntity>> itemsByOrderId = result.getRecords().isEmpty()
                ? Map.of()
                : orderItemMapper.selectList(Wrappers.<OrderItemEntity>lambdaQuery()
                        .in(OrderItemEntity::getOrderId,
                                result.getRecords().stream().map(OrderEntity::getId).toList()))
                .stream()
                .collect(Collectors.groupingBy(OrderItemEntity::getOrderId));

        List<Order> orders = result.getRecords().stream()
                .map(entity -> OrderConverter.toDomain(entity,
                        itemsByOrderId.getOrDefault(entity.getId(), List.of())))
                .toList();
        return new PageResult<>(orders, (int) result.getCurrent(), (int) result.getSize(), result.getTotal());
    }

    private List<OrderItemEntity> itemsOf(String orderId) {
        return orderItemMapper.selectList(Wrappers.<OrderItemEntity>lambdaQuery()
                .eq(OrderItemEntity::getOrderId, orderId));
    }
}
