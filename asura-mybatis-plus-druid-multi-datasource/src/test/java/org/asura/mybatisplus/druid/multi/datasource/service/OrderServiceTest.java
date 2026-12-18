package org.asura.mybatisplus.druid.multi.datasource.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.OrderRepository;
import org.asura.mybatisplus.druid.multi.datasource.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    private static final List<OrderItem> ITEMS = List.of(
            new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
            new OrderItem("鼠标垫", 2, new BigDecimal("30.00")));

    private final OrderRepository repository = mock(OrderRepository.class);

    private final OrderService service = new OrderService(repository);

    @Test
    @DisplayName("findAll 原样返回")
    void findAllDelegates() {
        List<Order> orders = List.of(order(1L, OrderStatus.CREATED, 0));
        when(repository.findAll()).thenReturn(orders);

        assertThat(service.findAll()).isSameAs(orders);
    }

    @Test
    @DisplayName("require 缺失抛 404")
    void requireMissing() {
        when(repository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(5L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("订单 不存在：5");
    }

    @Test
    @DisplayName("require 命中时原样返回，不再多查一次")
    void requirePresentReturnsTheOrder() {
        Order order = order(7L, OrderStatus.CREATED, 0);
        when(repository.findById(7L)).thenReturn(Optional.of(order));

        assertThat(service.require(7L)).isSameAs(order);
        verify(repository).findById(7L);
    }

    @Test
    @DisplayName("订单号重复直接 409，不再写库")
    void duplicateOrderNoConflicts() {
        when(repository.findByOrderNo("SO-1")).thenReturn(Optional.of(order(1L, OrderStatus.CREATED, 0)));

        assertThatThrownBy(() -> service.create(new CreateOrderCommand("SO-1", 1L, 2L, ITEMS)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("订单号已存在");

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("预检查漏过去、被唯一索引拦下时仍然是 409，不是 500")
    void duplicateKeyFromUniqueIndexAlsoConflicts() {
        // 两个请求同时通过预检查的窗口：save 打到 uk_t_order_order_no 抛 DuplicateKeyException，
        // 不翻译的话冒到 Controller 就是 500，调用方会当服务故障重试
        when(repository.findByOrderNo("SO-3")).thenReturn(Optional.empty());
        when(repository.save(any(Order.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry 'SO-3' for key 'uk_t_order_order_no'"));

        assertThatThrownBy(() -> service.create(new CreateOrderCommand("SO-3", 1L, 2L, ITEMS)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("订单号已存在：SO-3");
    }

    @Test
    @DisplayName("新建订单的金额由订单行算出，不信任请求里的值")
    void createComputesAmount() {
        when(repository.findByOrderNo("SO-2")).thenReturn(Optional.empty());
        when(repository.save(any(Order.class))).thenAnswer(invocation -> {
            Order toSave = invocation.getArgument(0);
            return new Order(9L, toSave.orderNo(), toSave.userId(), toSave.companyId(), toSave.amount(),
                    toSave.status(), toSave.items(), Instant.EPOCH, 0);
        });

        Order created = service.create(new CreateOrderCommand("SO-2", 1L, 2L, ITEMS));

        assertThat(created.id()).isEqualTo(9L);
        assertThat(created.amount()).isEqualByComparingTo("259.00");

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(OrderStatus.CREATED);
        assertThat(captor.getValue().items()).hasSize(2);
    }

    @Test
    @DisplayName("已取消的订单再次取消是幂等的，不碰数据库")
    void cancelIsIdempotent() {
        Order cancelled = order(7L, OrderStatus.CANCELLED, 3);
        when(repository.findById(7L)).thenReturn(Optional.of(cancelled));

        assertThat(service.cancel(7L)).isSameAs(cancelled);
        verify(repository, never()).updateStatus(any());
    }

    @Test
    @DisplayName("乐观锁更新影响 0 行说明被并发改了，抛 409")
    void cancelVersionConflict() {
        when(repository.findById(7L)).thenReturn(Optional.of(order(7L, OrderStatus.CREATED, 3)));
        when(repository.updateStatus(any(Order.class))).thenReturn(0);

        assertThatThrownBy(() -> service.cancel(7L))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发修改");
    }

    @Test
    @DisplayName("取消成功后以数据库里的最新状态为准重新读一次")
    void cancelReturnsFreshState() {
        Order created = order(7L, OrderStatus.CREATED, 3);
        Order cancelled = order(7L, OrderStatus.CANCELLED, 4);
        when(repository.findById(7L)).thenReturn(Optional.of(created), Optional.of(cancelled));
        when(repository.updateStatus(any(Order.class))).thenReturn(1);

        Order result = service.cancel(7L);

        assertThat(result.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(result.version()).isEqualTo(4);

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(repository).updateStatus(captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(captor.getValue().version()).isEqualTo(3);
    }

    private static Order order(Long id, OrderStatus status, int version) {
        return new Order(id, "SO-" + id, 1L, 2L, new BigDecimal("259.00"), status, ITEMS,
                Instant.EPOCH, version);
    }

}