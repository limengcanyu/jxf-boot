package org.asura.restful.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.asura.restful.dto.request.OrderCreateRequest;
import org.asura.restful.dto.response.OrderResponse;
import org.asura.restful.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 订单服务的纯单元测试。
 *
 * <p>接口层只覆盖了"创建 + 查列表"，状态机的几条拒绝规则、以及订单号流水号的跨天归零
 * 只有在直接调 service 时才跑得到——它们是这个类真正承载业务规则的地方。
 */
class OrderServiceImplTest {

    private OrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new OrderServiceImpl();
    }

    private OrderResponse create(String amount) {
        return service.createOrder(OrderCreateRequest.builder()
                .userId("u1")
                .totalAmount(new BigDecimal(amount))
                .remark("测试")
                .build());
    }

    @Test
    @DisplayName("创建订单：状态 0 且有状态描述，订单号带日期前缀")
    void createOrder() {
        OrderResponse order = create("99.99");

        assertThat(order.status()).isZero();
        assertThat(order.statusDesc()).isEqualTo("待支付");
        assertThat(order.orderNo()).startsWith("ORD" + LocalDate.now().toString().replace("-", ""));
    }

    @Test
    @DisplayName("状态机：0→1→2→3 可以逐步推进")
    void statusTransitions() {
        OrderResponse order = create("10.00");

        assertThat(service.updateOrder(order.id(), 1).statusDesc()).isEqualTo("已支付");
        assertThat(service.updateOrder(order.id(), 2).statusDesc()).isEqualTo("已发货");
        assertThat(service.updateOrder(order.id(), 3).statusDesc()).isEqualTo("已完成");
    }

    @Test
    @DisplayName("已完成与已取消的订单不允许再改状态")
    void refusesToChangeFinalStates() {
        OrderResponse finished = create("10.00");
        service.updateOrder(finished.id(), 1);
        service.updateOrder(finished.id(), 2);
        service.updateOrder(finished.id(), 3);
        assertThatThrownBy(() -> service.updateOrder(finished.id(), 1))
                .isInstanceOf(BusinessException.class)
                .hasMessage("订单状态不允许修改");

        OrderResponse cancelled = create("10.00");
        service.updateOrder(cancelled.id(), -1);
        assertThatThrownBy(() -> service.updateOrder(cancelled.id(), 0))
                .isInstanceOf(BusinessException.class)
                .hasMessage("订单状态不允许修改");
    }

    @Test
    @DisplayName("不在白名单里的状态码被拒，未知状态也不会出现 null 描述")
    void rejectsUnknownStatus() {
        OrderResponse order = create("10.00");

        assertThatThrownBy(() -> service.updateOrder(order.id(), 99))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无效的订单状态");
    }

    @Test
    @DisplayName("状态机：重复提交同一状态是幂等成功，不算非法流转")
    void sameStatusIsIdempotent() {
        OrderResponse order = create("10.00");

        assertThat(service.updateOrder(order.id(), 0).status()).isZero();
        service.updateOrder(order.id(), 1);
        service.updateOrder(order.id(), 2);
        assertThat(service.updateOrder(order.id(), 2).statusDesc()).isEqualTo("已发货");
        // 终态重复提交同样不报错
        service.updateOrder(order.id(), 3);
        assertThat(service.updateOrder(order.id(), 3).status()).isEqualTo(3);
    }

    @Test
    @DisplayName("状态机：不能跳过中间状态（待支付 → 已完成）")
    void refusesToSkipStates() {
        OrderResponse order = create("10.00");

        assertThatThrownBy(() -> service.updateOrder(order.id(), 3))
                .isInstanceOf(BusinessException.class)
                .hasMessage("不允许从「待支付」变更为「已完成」");
        assertThat(service.getOrderById(order.id()).status()).isZero();
    }

    @Test
    @DisplayName("状态机：不能往后退（已支付 → 待支付、已发货 → 已支付/已取消）")
    void refusesToGoBackwards() {
        OrderResponse paid = create("10.00");
        service.updateOrder(paid.id(), 1);
        assertThatThrownBy(() -> service.updateOrder(paid.id(), 0))
                .isInstanceOf(BusinessException.class)
                .hasMessage("不允许从「已支付」变更为「待支付」");

        OrderResponse shipped = create("10.00");
        service.updateOrder(shipped.id(), 1);
        service.updateOrder(shipped.id(), 2);
        assertThatThrownBy(() -> service.updateOrder(shipped.id(), 1))
                .isInstanceOf(BusinessException.class)
                .hasMessage("不允许从「已发货」变更为「已支付」");
        // 已发货不能取消：退货是逆向单据，不是把原单抹掉
        assertThatThrownBy(() -> service.updateOrder(shipped.id(), -1))
                .isInstanceOf(BusinessException.class)
                .hasMessage("不允许从「已发货」变更为「已取消」");
        assertThat(service.getOrderById(shipped.id()).status()).isEqualTo(2);
    }

    @Test
    @DisplayName("状态为 null 时回 400 语义（原来 Map.of().containsKey(null) 抛 NPE 变 500）")
    void rejectsNullStatus() {
        OrderResponse order = create("10.00");

        assertThatThrownBy(() -> service.updateOrder(order.id(), null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无效的订单状态");
        assertThat(service.getOrderById(order.id()).status()).isZero();
    }

    @Test
    @DisplayName("查/改/删不存在的订单都返回 404 语义")
    void missingOrder() {
        assertThatThrownBy(() -> service.getOrderById("nope"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("订单不存在");
        assertThatThrownBy(() -> service.updateOrder("nope", 1))
                .isInstanceOf(BusinessException.class)
                .hasMessage("订单不存在");
        assertThatThrownBy(() -> service.deleteOrder("nope"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("订单不存在");
    }

    @Test
    @DisplayName("删除成功后列表里就没有了")
    void deleteOrder() {
        OrderResponse order = create("10.00");

        service.deleteOrder(order.id());

        assertThat(service.listOrders(1, 10, null, "desc").data()).isEmpty();
    }

    @Test
    @DisplayName("排序：白名单三列 + 回落到创建时间，方向都生效")
    void sortsByWhitelistedFields() {
        OrderResponse first = create("20.00");
        OrderResponse second = create("10.00");
        service.updateOrder(second.id(), 1);
        service.updateOrder(second.id(), 2);

        assertThat(orderNos("orderNo", "asc").get(0)).isEqualTo(first.orderNo());
        assertThat(amounts("totalAmount", "asc")).containsExactly(new BigDecimal("10.00"), new BigDecimal("20.00"));
        assertThat(amounts("totalAmount", "desc")).containsExactly(new BigDecimal("20.00"), new BigDecimal("10.00"));
        assertThat(statuses("status", "asc")).containsExactly(0, 2);
        assertThat(orderNos("unknown", "asc")).hasSize(2);        // 未知字段回落创建时间
        assertThat(orderNos(null, "desc")).hasSize(2);            // 不传字段同样不报错
    }

    @Test
    @DisplayName("订单流水号单调递增，跨天后从 1 重新开始")
    void orderNoResetsNextDay() {
        OrderResponse today = create("1.00");
        assertThat(today.orderNo()).endsWith("000001");

        OrderResponse second = create("1.00");
        assertThat(second.orderNo()).endsWith("000002");

        // 把"上次流水号的日期"改成昨天，下一次创建必须把流水号归零再 +1
        ReflectionTestUtils.setField(service, "sequenceDate", LocalDate.now().minusDays(1));
        OrderResponse afterRollover = create("1.00");

        assertThat(afterRollover.orderNo()).endsWith("000001");
    }

    @Test
    @DisplayName("全程未通过校验的状态码不会污染已有订单")
    void rejectedStatusLeavesOrderUntouched() {
        OrderResponse order = create("5.00");

        assertThatThrownBy(() -> service.updateOrder(order.id(), 42))
                .isInstanceOf(BusinessException.class);

        assertThat(service.getOrderById(order.id()).status()).isZero();
    }

    private List<String> orderNos(String sortBy, String sortDir) {
        return service.listOrders(1, 10, sortBy, sortDir).data().stream().map(OrderResponse::orderNo).toList();
    }

    private List<BigDecimal> amounts(String sortBy, String sortDir) {
        return service.listOrders(1, 10, sortBy, sortDir).data().stream().map(OrderResponse::totalAmount).toList();
    }

    private List<Integer> statuses(String sortBy, String sortDir) {
        return service.listOrders(1, 10, sortBy, sortDir).data().stream().map(OrderResponse::status).toList();
    }
}