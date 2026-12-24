package org.asura.ddd.structure.order.infrastructure.persistence;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.model.PageResult;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单仓储：主从表一起取、订单行整体重写、乐观锁影响 0 行时 409。
 */
class OrderRepositoryImplTest {

    private OrderMapper orderMapper;
    private OrderItemMapper orderItemMapper;
    private OrderRepositoryImpl repository;

    @BeforeAll
    static void registerTableInfo() {
        // LambdaQueryWrapper 要把方法引用解析成列名，需要 TableInfo 缓存；
        // 纯单测不启 MyBatis-Plus 上下文，这里手工注册一次。
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                OrderEntity.class);
    }

    @BeforeEach
    void setUp() {
        orderMapper = mock(OrderMapper.class);
        orderItemMapper = mock(OrderItemMapper.class);
        repository = new OrderRepositoryImpl(orderMapper, orderItemMapper);
    }

    @Test
    void findByIdReturnsEmptyWhenOrderIsMissing() {
        when(orderMapper.selectById("nope")).thenReturn(null);

        assertThat(repository.findById("nope")).isEmpty();
        verify(orderItemMapper, never()).selectList(any());
    }

    @Test
    void findByIdLoadsItemsWithTheOrder() {
        when(orderMapper.selectById("o1")).thenReturn(orderEntity());
        when(orderItemMapper.selectList(any())).thenReturn(List.of(itemEntity("l1"), itemEntity("l2")));

        Optional<Order> order = repository.findById("o1");

        assertThat(order).isPresent();
        assertThat(order.get().items()).hasSize(2);
        assertThat(order.get().totalAmount()).isEqualByComparingTo("798.00");
    }

    @Test
    void saveInsertsOrderAndItemsOnlyOnce() {
        when(orderMapper.selectById("o1")).thenReturn(null);
        Order order = order();

        assertThat(repository.save(order)).isSameAs(order);

        verify(orderMapper).insert(any(OrderEntity.class));
        verify(orderItemMapper, times(1)).insert(any(OrderItemEntity.class));
        // 订单行只在下单时写一次：删了再插的写法会让每次状态流转都重写一遍明细
        verify(orderItemMapper, never()).delete(any());
    }

    @Test
    void saveUpdatesExistingOrder() {
        OrderEntity existing = orderEntity();
        // 既有行的状态与总数故意与内存里的订单不同，否则「没 copy」也能通过断言
        existing.setStatus("PAID");
        existing.setTotalAmount(new java.math.BigDecimal("1.00"));
        when(orderMapper.selectById("o1")).thenReturn(existing);
        when(orderMapper.updateById(any(OrderEntity.class))).thenReturn(1);

        Order order = order();
        assertThat(repository.save(order)).isSameAs(order);

        org.mockito.ArgumentCaptor<OrderEntity> updated = org.mockito.ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).updateById(updated.capture());
        assertThat(updated.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(updated.getValue().getTotalAmount()).isEqualByComparingTo("798.00");
    }

    @Test
    void saveReportsConflictWhenVersionDoesNotMatch() {
        when(orderMapper.selectById("o1")).thenReturn(orderEntity());
        when(orderMapper.updateById(any(OrderEntity.class))).thenReturn(0);

        assertThatThrownBy(() -> repository.save(order()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发修改");
        verify(orderItemMapper, never()).delete(any());
    }

    @Test
    void searchFiltersByUserAndStatusWhenGiven() {
        Page<OrderEntity> page = new Page<>(1, 20);
        page.setRecords(List.of());
        page.setTotal(0);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<OrderEntity>>
                captor = org.mockito.ArgumentCaptor.forClass(
                        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);

        repository.search("u1", OrderStatus.PENDING, 1, 20);

        verify(orderMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase(java.util.Locale.ROOT);
        assertThat(sql)
                .as("订单列表不按用户过滤会把别人的订单返回给当前用户")
                .contains("user_id");
        assertThat(sql)
                .as("状态过滤失效时「待支付」列表里会混进已支付订单")
                .contains("status");
    }

    @Test
    void searchDoesNotFilterWhenConditionsAreBlank() {
        Page<OrderEntity> page = new Page<>(1, 20);
        page.setRecords(List.of());
        page.setTotal(0);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<OrderEntity>>
                captor = org.mockito.ArgumentCaptor.forClass(
                        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);

        repository.search("  ", null, 1, 20);

        verify(orderMapper).selectPage(any(), captor.capture());
        assertThat(captor.getValue().getSqlSegment().toLowerCase(java.util.Locale.ROOT))
                .doesNotContain("user_id")
                .doesNotContain("status");
    }

    @Test
    void searchWithoutRowsSkipsItemQuery() {
        Page<OrderEntity> page = new Page<>(1, 20);
        page.setRecords(List.of());
        page.setTotal(0);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<Order> result = repository.search(null, null, 1, 20);

        assertThat(result.items()).isEmpty();
        assertThat(result.total()).isZero();
        verify(orderItemMapper, never()).selectList(any());
    }

    @Test
    void searchLoadsAllPageItemsInOneQueryAndGroupsThem() {
        Page<OrderEntity> page = new Page<>(1, 20);
        page.setRecords(List.of(orderEntity()));
        page.setTotal(1);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        when(orderItemMapper.selectList(any())).thenReturn(List.of(itemEntity("l1"), itemEntity("l2")));

        PageResult<Order> result = repository.search("u1", OrderStatus.PENDING, 1, 20);

        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).items()).hasSize(2);
        verify(orderItemMapper, times(1)).selectList(any());
    }

    @Test
    void searchKeepsRowsWithoutItems() {
        Page<OrderEntity> page = new Page<>(1, 20);
        page.setRecords(List.of(orderEntity()));
        page.setTotal(1);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);
        when(orderItemMapper.selectList(any())).thenReturn(List.of());

        assertThat(repository.search("  ", null, 1, 20).items().get(0).items()).isEmpty();
    }

    private static OrderEntity orderEntity() {
        OrderEntity entity = new OrderEntity();
        entity.setId("o1");
        entity.setUserId("u1");
        entity.setShippingProvince("浙江省");
        entity.setShippingCity("杭州市");
        entity.setShippingDistrict("西湖区");
        entity.setShippingDetail("文三路 100 号");
        entity.setShippingZipCode("310000");
        entity.setTotalAmount(new BigDecimal("798.00"));
        entity.setStatus("PENDING");
        entity.setVersion(1L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private static OrderItemEntity itemEntity(String id) {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setId(id);
        entity.setOrderId("o1");
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(1);
        return entity;
    }

    private static Order order() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Order.reconstruct("o1", "u1",
                new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"),
                OrderStatus.PENDING,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2)), now, now);
    }
}