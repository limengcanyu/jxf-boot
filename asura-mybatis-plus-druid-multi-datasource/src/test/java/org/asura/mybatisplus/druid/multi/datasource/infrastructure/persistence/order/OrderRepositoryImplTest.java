package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.converter.OrderConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderItemEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.mapper.OrderItemMapper;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.mapper.OrderMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单仓储：头表 + 行表两次写、行表按订单聚合、乐观锁更新只带 id/status/version。
 */
class OrderRepositoryImplTest {

    private static final List<OrderItem> ITEMS = List.of(
            new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
            new OrderItem("鼠标垫", 2, new BigDecimal("30.00")));

    private final OrderMapper orderMapper = mock(OrderMapper.class);

    private final OrderItemMapper itemMapper = mock(OrderItemMapper.class);

    private final OrderRepositoryImpl repository =
            new OrderRepositoryImpl(orderMapper, itemMapper, new OrderConverter());

    @Test
    @DisplayName("save 先插头表拿到自增 id，再逐行插明细")
    void saveInsertsHeaderThenItems() {
        when(orderMapper.insert(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity entity = invocation.getArgument(0);
            entity.setId(11L);
            return 1;
        });

        Order saved = repository.save(Order.create("SO-1", 1L, 2L, ITEMS));

        assertThat(saved.id()).isEqualTo(11L);
        assertThat(saved.amount()).isEqualByComparingTo("259.00");
        assertThat(saved.items()).hasSize(2);

        ArgumentCaptor<OrderItemEntity> itemCaptor = ArgumentCaptor.forClass(OrderItemEntity.class);
        verify(itemMapper, times(2)).insert(itemCaptor.capture());
        assertThat(itemCaptor.getAllValues())
                .allSatisfy(item -> assertThat(item.getOrderId()).isEqualTo(11L));
    }

    @Test
    @DisplayName("findById 查不到返回 empty，不查明细")
    void findByIdMissing() {
        when(orderMapper.selectById(1L)).thenReturn(null);

        assertThat(repository.findById(1L)).isEmpty();
        verify(itemMapper, times(0)).selectList(any());
    }

    @Test
    @DisplayName("findById 命中时按 order_id 查明细并组装")
    void findByIdLoadsItems() {
        when(orderMapper.selectById(1L)).thenReturn(entity(1L, "SO-1", "CREATED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(itemEntity(1L, "机械键盘")));

        Optional<Order> found = repository.findById(1L);

        assertThat(found).isPresent();
        assertThat(found.get().items()).extracting(OrderItem::productName).containsExactly("机械键盘");
    }

    @Test
    @DisplayName("findByOrderNo 命中/未命中")
    void findByOrderNo() {
        when(orderMapper.selectOne(any())).thenReturn(entity(2L, "SO-2", "CANCELLED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(itemEntity(2L, "鼠标垫")));

        assertThat(repository.findByOrderNo("SO-2")).get()
                .extracting(Order::status).isEqualTo(OrderStatus.CANCELLED);

        when(orderMapper.selectOne(any())).thenReturn(null);
        assertThat(repository.findByOrderNo("SO-404")).isEmpty();
    }

    @Test
    @DisplayName("findAll 按 id 倒序查出后逐个补明细")
    void findAllLoadsItems() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(2L, "SO-2", "CREATED")));
        when(itemMapper.selectList(any())).thenReturn(List.of(itemEntity(2L, "键盘")));

        assertThat(repository.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("updateStatus 只带 id/status/version，靠拦截器拼乐观锁条件")
    void updateStatusCarriesVersion() {
        when(orderMapper.updateById(any(OrderEntity.class))).thenReturn(1);
        Order order = new Order(7L, "SO-1", 1L, 2L, new BigDecimal("259.00"),
                OrderStatus.CANCELLED, ITEMS, Instant.EPOCH, 3);

        int updated = repository.updateStatus(order);

        assertThat(updated).isEqualTo(1);
        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).updateById(captor.capture());
        OrderEntity patch = captor.getValue();
        assertThat(patch.getId()).isEqualTo(7L);
        assertThat(patch.getStatus()).isEqualTo("CANCELLED");
        assertThat(patch.getVersion()).isEqualTo(3);
        assertThat(patch.getOrderNo()).isNull();
    }

    private static OrderEntity entity(Long id, String orderNo, String status) {
        OrderEntity entity = new OrderEntity();
        entity.setId(id);
        entity.setOrderNo(orderNo);
        entity.setUserId(1L);
        entity.setCompanyId(2L);
        entity.setAmount(new BigDecimal("199.00"));
        entity.setStatus(status);
        entity.setCreatedAt(Instant.EPOCH);
        entity.setVersion(0);
        return entity;
    }

    private static OrderItemEntity itemEntity(Long orderId, String productName) {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setId(1L);
        entity.setOrderId(orderId);
        entity.setProductName(productName);
        entity.setQuantity(1);
        entity.setPrice(new BigDecimal("199.00"));
        return entity;
    }

}