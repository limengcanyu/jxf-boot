package org.asura.mybatisplus.sharding.jdbc.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.asura.mybatisplus.sharding.jdbc.exception.ConflictException;
import org.asura.mybatisplus.sharding.jdbc.exception.ResourceNotFoundException;
import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    OrderRepository orderRepository;

    @InjectMocks
    OrderService orderService;

    @Test
    void pageRejectsOversizedSizeBeforeHittingTheShardLayer() {
        assertThatThrownBy(() -> orderService.page(1, OrderService.MAX_PAGE_SIZE + 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size 不能超过");
        verify(orderRepository, never()).page(anyLong(), anyLong());
    }

    @Test
    void pageAcceptsTheBoundarySize() {
        when(orderRepository.page(1, OrderService.MAX_PAGE_SIZE)).thenReturn(new PageResult<>(List.of(), 0, 1, 200));

        assertThat(orderService.page(1, OrderService.MAX_PAGE_SIZE).size()).isEqualTo(200);
    }

    @Test
    void placeRejectsDuplicateOrderNoBeforeInserting() {
        Order existing = order(1L, "SO-DUP", OrderStatus.CREATED);
        when(orderRepository.findByOrderNo("SO-DUP")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> orderService.place(new CreateOrderCommand("SO-DUP", 1L, BigDecimal.ONE)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("SO-DUP");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void placeInsertsWhenOrderNoIsFree() {
        when(orderRepository.findByOrderNo("SO-1")).thenReturn(Optional.empty());
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> withId(invocation.getArgument(0), 100L));

        Order saved = orderService.place(new CreateOrderCommand("SO-1", 3L, new BigDecimal("2.50")));

        assertThat(saved.id()).isEqualTo(100L);
        assertThat(saved.userId()).isEqualTo(3L);
        assertThat(saved.status()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void requireTranslatesMissingRowTo404() {
        when(orderRepository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.require(9L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("9");
    }

    @Test
    void requireReturnsPersistedOrder() {
        Order order = order(9L, "SO-9", OrderStatus.PAID);
        when(orderRepository.findById(9L)).thenReturn(Optional.of(order));

        assertThat(orderService.require(9L)).isSameAs(order);
    }

    @Test
    void cancelWritesOnlyWhenStatusIsNotFinal() {
        Order created = order(5L, "SO-5", OrderStatus.CREATED);
        Order cancelled = order(5L, "SO-5", OrderStatus.CANCELLED);
        when(orderRepository.findById(5L)).thenReturn(Optional.of(created), Optional.of(cancelled));

        Order result = orderService.cancel(5L);

        assertThat(result.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository).updateStatus(eq(5L), eq(OrderStatus.CANCELLED.name()));
    }

    @Test
    void cancelIsIdempotentAndSkipsTheUpdate() {
        Order cancelled = order(6L, "SO-6", OrderStatus.CANCELLED);
        when(orderRepository.findById(6L)).thenReturn(Optional.of(cancelled));

        assertThat(orderService.cancel(6L)).isSameAs(cancelled);
        verify(orderRepository, never()).updateStatus(any(), any());
    }

    @Test
    void delegatesReadOperations() {
        List<Order> orders = List.of(order(1L, "SO-A", OrderStatus.CREATED));
        PageResult<Order> page = new PageResult<>(orders, 1, 1, 10);
        when(orderRepository.findByUserId(11L)).thenReturn(orders);
        when(orderRepository.page(1, 10)).thenReturn(page);
        when(orderRepository.count()).thenReturn(42L);

        assertThat(orderService.listByUser(11L)).isSameAs(orders);
        assertThat(orderService.page(1, 10)).isSameAs(page);
        assertThat(orderService.count()).isEqualTo(42L);
    }

    private static Order withId(Order order, Long id) {
        return new Order(id, order.orderNo(), order.userId(), order.amount(), order.status(), order.createdAt());
    }

    static Order order(Long id, String orderNo, OrderStatus status) {
        return new Order(id, orderNo, 1L, new BigDecimal("1.00"), status, Instant.EPOCH);
    }

    /**
     * 分库键 user_id 传负数时，ShardingSphere 会拼出 {@code ds_-1} 并抛
     * {@code No sharding database route info}，被翻成 {@code DataIntegrityViolationException} → 500。
     * 这是调用方写错参数，必须在进分片层之前就回 400。
     */
    @Test
    void listByUserRejectsNonPositiveShardKeyBeforeRouting() {
        assertThatThrownBy(() -> orderService.listByUser(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
        assertThatThrownBy(() -> orderService.listByUser(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
        assertThatThrownBy(() -> orderService.listByUser(null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(orderRepository, never()).findByUserId(anyLong());
    }

    @Test
    void requireRejectsNonPositiveIdBeforeRouting() {
        assertThatThrownBy(() -> orderService.require(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 id");
        verify(orderRepository, never()).findById(anyLong());
    }

    @Test
    void requireRejectsNullIdBeforeRouting() {
        // `id == null || id <= 0` 的另一半：null 会先短路，不能让 null 走到 findById 变成
        // MyBatis 的 "argument type mismatch"（500），这里是调用方路径参数写错，400 才对
        assertThatThrownBy(() -> orderService.require(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null");
        verify(orderRepository, never()).findById(anyLong());
    }
}
