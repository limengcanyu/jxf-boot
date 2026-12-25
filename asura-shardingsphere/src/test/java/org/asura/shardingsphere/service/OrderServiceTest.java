package org.asura.shardingsphere.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.domain.repository.OrderRepository;
import org.asura.shardingsphere.exception.ConflictException;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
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
import static org.mockito.Mockito.times;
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
    void placeRejectsDuplicateOrderNoBeforeInsert() {
        when(orderRepository.findByOrderNo("SO-1")).thenReturn(Optional.of(order(1L, OrderStatus.CREATED)));

        assertThatThrownBy(() -> orderService.place(new CreateOrderCommand("SO-1", 1L, BigDecimal.ONE)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("SO-1");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void placeInsertsWhenOrderNoIsFree() {
        when(orderRepository.findByOrderNo("SO-2")).thenReturn(Optional.empty());
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, Order.class).withId(88L));

        Order saved = orderService.place(new CreateOrderCommand("SO-2", 2L, new BigDecimal("2.00")));

        assertThat(saved.id()).isEqualTo(88L);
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
    void pageRejectsNonPositivePaging() {
        assertThatThrownBy(() -> orderService.page(0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("页码");
        assertThatThrownBy(() -> orderService.page(1, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("页码");
        verify(orderRepository, never()).page(anyLong(), anyLong());
    }

    @Test
    void pageDelegatesValidArguments() {
        PageResult<Order> page = new PageResult<>(List.of(order(1L, OrderStatus.CREATED)), 1, 2, 5);
        when(orderRepository.page(2, 5)).thenReturn(page);

        assertThat(orderService.page(2, 5)).isSameAs(page);
    }

    @Test
    void cancelWritesAndDoesNotReRead() {
        when(orderRepository.findById(3L)).thenReturn(Optional.of(order(3L, OrderStatus.CREATED)));

        Order cancelled = orderService.cancel(3L);

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository).updateStatus(3L, OrderStatus.CANCELLED);
        // 只许读一次（require 里那次）。回读会落到副本，复制延迟期间读到的是 CREATED
        verify(orderRepository, times(1)).findById(3L);
    }

    @Test
    void cancelIsIdempotentWithoutTouchingTheRowAgain() {
        when(orderRepository.findById(6L)).thenReturn(Optional.of(order(6L, OrderStatus.CANCELLED)));

        assertThat(orderService.cancel(6L).status()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository, times(1)).updateStatus(6L, OrderStatus.CANCELLED);
        verify(orderRepository, times(1)).findById(6L);
    }

    @Test
    void requireRejectsNullIdBeforeRouting() {
        assertThatThrownBy(() -> orderService.require(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 id");
        verify(orderRepository, never()).findById(any());
    }

    @Test
    void deleteRequiresTheRowFirst() {
        when(orderRepository.findById(4L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.delete(4L)).isInstanceOf(ResourceNotFoundException.class);
        verify(orderRepository, never()).deleteById(any());
    }

    @Test
    void deleteRemovesExistingRow() {
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order(5L, OrderStatus.CREATED)));

        orderService.delete(5L);

        verify(orderRepository).deleteById(eq(5L));
    }

    @Test
    void listAndCountDelegate() {
        List<Order> orders = List.of(order(1L, OrderStatus.CREATED));
        when(orderRepository.findByUserId(7L)).thenReturn(orders);
        when(orderRepository.count()).thenReturn(12L);

        assertThat(orderService.listByUser(7L)).isSameAs(orders);
        assertThat(orderService.count()).isEqualTo(12L);
    }

    private static Order order(Long id, OrderStatus status) {
        return new Order(id, 1L, "SO-" + id, BigDecimal.ONE, status, LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    /**
     * 分库 profile 下 user_id 是分库键：负数会被拼成 ds_-1，ShardingSphere 报
     * "No sharding database route info" 并被翻成 DataIntegrityViolationException → 500。
     * 这是调用方写错参数，必须在进分片层之前就回 400。
     */
    @Test
    void listByUserRejectsNonPositiveShardKeyBeforeRouting() {
        assertThatThrownBy(() -> orderService.listByUser(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
        assertThatThrownBy(() -> orderService.listByUser(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> orderService.listByUser(null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(orderRepository, never()).findByUserId(anyLong());
    }

    @Test
    void requireRejectsNonPositiveIdBeforeRouting() {
        assertThatThrownBy(() -> orderService.require(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 id");
        // 0 也会被拼成 t_order_0 之外的非法后缀，必须一起挡（<= 0 的 <= 侧边界）
        assertThatThrownBy(() -> orderService.require(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("订单 id");
        verify(orderRepository, never()).findById(anyLong());
    }

    @Test
    void requireAcceptsTheSmallestPositiveId() {
        Order stored = order(1L, OrderStatus.CREATED);
        when(orderRepository.findById(1L)).thenReturn(Optional.of(stored));

        assertThat(orderService.require(1L)).isSameAs(stored);
    }

    @Test
    void pageAcceptsTheLowerBoundOfBothAxes() {
        PageResult<Order> page = new PageResult<>(List.of(order(1L, OrderStatus.CREATED)), 1, 1, 1);
        when(orderRepository.page(1, 1)).thenReturn(page);

        assertThat(orderService.page(1, 1)).isSameAs(page);
    }
}
