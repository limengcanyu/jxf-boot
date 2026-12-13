package org.asura.mybatisplus.druid.multi.datasource.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.service.CompanyService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderPlacementService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderService;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.CreateOrderRequest;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.OrderDetailResponse;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.OrderItemRequest;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.OrderResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderControllerTest {

    private static final List<OrderItem> ITEMS = List.of(
            new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
            new OrderItem("鼠标垫", 2, new BigDecimal("30.00")));

    private static final Order ORDER = new Order(1L, "SO-1", 1L, 2L, new BigDecimal("259.00"),
            OrderStatus.CREATED, ITEMS, Instant.EPOCH, 0);

    private final OrderService orderService = mock(OrderService.class);

    private final OrderPlacementService placementService = mock(OrderPlacementService.class);

    private final UserService userService = mock(UserService.class);

    private final CompanyService companyService = mock(CompanyService.class);

    private final OrderController controller =
            new OrderController(orderService, placementService, userService, companyService);

    @Test
    @DisplayName("列表把领域对象映射成响应，状态用枚举名")
    void listMapsOrders() {
        when(orderService.findAll()).thenReturn(List.of(ORDER));

        List<OrderResponse> body = controller.list();

        assertThat(body).hasSize(1);
        assertThat(body.get(0).orderNo()).isEqualTo("SO-1");
        assertThat(body.get(0).status()).isEqualTo("CREATED");
        assertThat(body.get(0).items()).hasSize(2);
        assertThat(body.get(0).items().get(0).subtotal()).isEqualByComparingTo("199.00");
    }

    @Test
    @DisplayName("按 id 查询直接映射")
    void getMapsOrder() {
        when(orderService.require(1L)).thenReturn(ORDER);

        assertThat(controller.get(1L).id()).isEqualTo(1L);
    }

    @Test
    @DisplayName("跨库详情：订单库 + 用户库 + 公司库各查一次再组装")
    void detailAssemblesThreeDatabases() {
        when(orderService.require(1L)).thenReturn(ORDER);
        when(userService.require(1L)).thenReturn(new User(1L, "alice", "爱丽丝", 2, Instant.EPOCH));
        when(companyService.require(2L)).thenReturn(new Company(2L, "C001", "成都光影科技有限公司"));

        OrderDetailResponse detail = controller.detail(1L);

        assertThat(detail.order().orderNo()).isEqualTo("SO-1");
        assertThat(detail.user().username()).isEqualTo("alice");
        assertThat(detail.company().code()).isEqualTo("C001");
    }

    @Test
    @DisplayName("下单返回 201 + Location，请求映射成命令且金额由订单行算")
    void createReturnsCreated() {
        CreateOrderRequest request = new CreateOrderRequest("SO-1", 1L, 2L, List.of(
                new OrderItemRequest("机械键盘", 1, new BigDecimal("199.00")),
                new OrderItemRequest("鼠标垫", 2, new BigDecimal("30.00"))));
        when(placementService.place(any(CreateOrderCommand.class))).thenReturn(ORDER);

        ResponseEntity<OrderResponse> response = controller.create(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getLocation()).hasToString("/api/orders/1");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().amount()).isEqualByComparingTo("259.00");

        ArgumentCaptor<CreateOrderCommand> captor = ArgumentCaptor.forClass(CreateOrderCommand.class);
        verify(placementService).place(captor.capture());
        assertThat(captor.getValue().orderNo()).isEqualTo("SO-1");
        assertThat(captor.getValue().items()).hasSize(2);
    }

    @Test
    @DisplayName("取消订单返回最新状态")
    void cancelReturnsOrder() {
        Order cancelled = new Order(1L, "SO-1", 1L, 2L, new BigDecimal("259.00"),
                OrderStatus.CANCELLED, ITEMS, Instant.EPOCH, 1);
        when(orderService.cancel(1L)).thenReturn(cancelled);

        assertThat(controller.cancel(1L).status()).isEqualTo("CANCELLED");
    }

}