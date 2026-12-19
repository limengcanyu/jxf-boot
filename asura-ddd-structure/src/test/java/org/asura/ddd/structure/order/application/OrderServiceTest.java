package org.asura.ddd.structure.order.application;

import org.asura.ddd.structure.inventory.api.InventoryApi;
import org.asura.ddd.structure.order.application.dto.OrderLineCommand;
import org.asura.ddd.structure.order.application.dto.PlaceOrderCommand;
import org.asura.ddd.structure.order.domain.exception.IllegalOrderTransitionException;
import org.asura.ddd.structure.order.domain.exception.OrderNotFoundException;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.order.domain.repository.OrderRepository;
import org.asura.ddd.structure.shared.model.PageResult;
import org.asura.ddd.structure.user.api.UserApi;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单应用服务：跨模块协作的顺序与事务边界。
 * <p>
 * 这里不验库存聚合本身，只验"该锁的锁了、该退的退了、状态不对就拦住"。
 */
class OrderServiceTest {

    private static final ShippingAddress ADDRESS =
            new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000");

    private OrderRepository repository;
    private UserApi userApi;
    private InventoryApi inventoryApi;
    private OrderService service;

    @BeforeEach
    void setUp() {
        repository = mock(OrderRepository.class);
        userApi = mock(UserApi.class);
        inventoryApi = mock(InventoryApi.class);
        service = new OrderService(repository, userApi, inventoryApi);
        when(repository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void placeChecksUserTakesPriceFromInventoryAndReservesEachLine() {
        when(inventoryApi.requireProduct("p1"))
                .thenReturn(new InventoryApi.ProductSnapshot("p1", "机械键盘", new BigDecimal("399.00")));
        when(inventoryApi.requireProduct("p3"))
                .thenReturn(new InventoryApi.ProductSnapshot("p3", "鼠标", new BigDecimal("99.00")));

        Order order = service.place(command("u1", new OrderLineCommand("p1", 2), new OrderLineCommand("p3", 1)));

        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.totalAmount()).isEqualByComparingTo("897.00");
        assertThat(order.items()).extracting(OrderItem::productName).containsExactly("机械键盘", "鼠标");
        verify(userApi).requireActive("u1");
        verify(inventoryApi).reserve("p1", 2);
        verify(inventoryApi).reserve("p3", 1);
        verify(repository).save(order);
    }

    @Test
    void placeStopsWhenUserIsNotActive() {
        // 禁用账号下单是 409 而不是 404：用户是存在的，只是不允许下单
        org.mockito.Mockito.doThrow(new org.asura.ddd.structure.shared.exception.ConflictException("账号已禁用，不能继续下单：u1"))
                .when(userApi).requireActive("u1");

        assertThatThrownBy(() -> service.place(command("u1", new OrderLineCommand("p1", 1))))
                .isInstanceOf(org.asura.ddd.structure.shared.exception.ConflictException.class)
                .hasMessageContaining("已禁用");
        verify(inventoryApi, never()).reserve(any(), org.mockito.ArgumentMatchers.anyInt());
        verify(repository, never()).save(any());
    }

    @Test
    void lifecycleUpdatesStatusEachStep() {
        when(repository.findById("o1")).thenReturn(Optional.of(order(OrderStatus.PENDING)));

        assertThat(service.confirm("o1").status()).isEqualTo(OrderStatus.CONFIRMED);

        when(repository.findById("o1")).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));
        assertThat(service.pay("o1").status()).isEqualTo(OrderStatus.PAID);

        when(repository.findById("o1")).thenReturn(Optional.of(order(OrderStatus.PAID)));
        assertThat(service.ship("o1").status()).isEqualTo(OrderStatus.SHIPPED);

        when(repository.findById("o1")).thenReturn(Optional.of(order(OrderStatus.SHIPPED)));
        assertThat(service.complete("o1").status()).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void shipTurnsReservationIntoRealDeductionPerProduct() {
        when(repository.findById("o1")).thenReturn(Optional.of(twoLinesSameProduct(OrderStatus.PAID)));

        service.ship("o1");

        verify(inventoryApi).confirmShipment("p1", 5);
        verify(inventoryApi, never()).release(any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void cancelReturnsReservationPerProduct() {
        when(repository.findById("o1")).thenReturn(Optional.of(twoLinesSameProduct(OrderStatus.PENDING)));

        Order cancelled = service.cancel("o1");

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(inventoryApi).release("p1", 5);
    }

    @Test
    void illegalTransitionIsRejectedBeforeTouchingInventory() {
        when(repository.findById("o1")).thenReturn(Optional.of(order(OrderStatus.SHIPPED)));

        assertThatThrownBy(() -> service.cancel("o1"))
                .isInstanceOf(IllegalOrderTransitionException.class);
        verify(inventoryApi, never()).release(any(), org.mockito.ArgumentMatchers.anyInt());
        verify(repository, never()).save(any());
    }

    @Test
    void requireThrows404AndSearchPassesFilters() {
        when(repository.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.require("missing"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("missing");

        PageResult<Order> page = new PageResult<>(List.of(order(OrderStatus.PENDING)), 1, 20, 1);
        when(repository.search("u1", OrderStatus.PENDING, 1, 20)).thenReturn(page);
        assertThat(service.search("u1", OrderStatus.PENDING, 1, 20)).isSameAs(page);
    }

    private static PlaceOrderCommand command(String userId, OrderLineCommand... lines) {
        return new PlaceOrderCommand(userId, ADDRESS, List.of(lines));
    }

    private static Order order(OrderStatus status) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Order.reconstruct("o1", "u1", ADDRESS, status,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2)), now, now);
    }

    private static Order twoLinesSameProduct(OrderStatus status) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Order.reconstruct("o1", "u1", ADDRESS, status, List.of(
                OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2),
                OrderItem.reconstruct("l2", "p1", "机械键盘", new BigDecimal("399.00"), 3)), now, now);
    }
}