package org.asura.ddd.structure.order;

import org.asura.ddd.structure.order.domain.exception.IllegalOrderTransitionException;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单聚合的规则。
 * <p>
 * 纯单元测试：聚合本身不依赖 Spring 与数据库，所以这里直接 new 出来验证——
 * 这也是把业务规则放在聚合里的好处，一条规则一个用例，跑完不到 0.1 秒。
 */
class OrderTest {

    private static final ShippingAddress ADDRESS =
            new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000");

    @Test
    void totalAmountIsComputedFromLines() {
        Order order = Order.place("u1", ADDRESS, List.of(
                OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 2),
                OrderItem.create("p3", "鼠标", new BigDecimal("99.00"), 1)));

        assertThat(order.totalAmount()).isEqualByComparingTo(new BigDecimal("897.00"));
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void statusGoesThroughTheWholeLifecycle() {
        Order order = newOrder();

        order.confirm();
        order.pay();
        order.ship();
        order.complete();

        assertThat(order.status()).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void cannotSkipSteps() {
        Order order = newOrder();

        assertThatThrownBy(order::pay)
                .isInstanceOf(IllegalOrderTransitionException.class)
                .hasMessageContaining("PENDING")
                .hasMessageContaining("PAID");
    }

    @Test
    void everyTransitionChecksItsPrecondition() {
        Order pending = newOrder();
        // 四个迁移各有各的入口状态：只测 pay 一条的话，另外三个删掉 requireStatus 照样绿
        assertThatThrownBy(pending::ship).isInstanceOf(IllegalOrderTransitionException.class);
        assertThatThrownBy(pending::complete).isInstanceOf(IllegalOrderTransitionException.class);

        pending.confirm();
        assertThatThrownBy(pending::confirm).isInstanceOf(IllegalOrderTransitionException.class);

        pending.pay();
        assertThatThrownBy(pending::pay).isInstanceOf(IllegalOrderTransitionException.class);

        pending.ship();
        assertThatThrownBy(pending::ship).isInstanceOf(IllegalOrderTransitionException.class);

        pending.complete();
        assertThat(pending.status()).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    void timestampsAreAlwaysPresent() {
        Order order = newOrder();

        assertThat(order.createdAt()).isNotNull();
        assertThat(order.updatedAt()).isNotNull();
    }

    @Test
    void cannotCancelAfterShipping() {
        Order order = newOrder();
        order.confirm();
        order.pay();
        order.ship();

        assertThatThrownBy(order::cancel)
                .isInstanceOf(IllegalOrderTransitionException.class)
                .hasMessageContaining("已发货");
    }

    @Test
    void cancelIsAllowedBeforeShipping() {
        Order order = newOrder();
        order.confirm();

        order.cancel();

        assertThat(order.status()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void emptyOrderIsRejected() {
        assertThatThrownBy(() -> Order.place("u1", ADDRESS, List.of()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("至少要有一个商品");
    }

    @Test
    void stockReleasesAreGroupedByProduct() {
        Order order = Order.place("u1", ADDRESS, List.of(
                OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 2),
                OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 3),
                OrderItem.create("p3", "鼠标", new BigDecimal("99.00"), 1)));

        assertThat(order.stockReleases())
                .extracting(Order.StockRelease::productId, Order.StockRelease::quantity)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("p1", 5),
                        org.assertj.core.groups.Tuple.tuple("p3", 1));
    }

    @Test
    void placeRejectsMissingUserAddressAndEmptyLines() {
        assertThatThrownBy(() -> Order.place("  ", ADDRESS,
                List.of(OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 1))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("下单人不能为空");
        assertThatThrownBy(() -> Order.place("u1", null,
                List.of(OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 1))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("收货地址不能为空");
    }

    @Test
    void reconstructKeepsStoredState() {
        Order order = Order.place("u1", ADDRESS,
                List.of(OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 1)));
        Order restored = Order.reconstruct(order.id(), "u1", ADDRESS, OrderStatus.PAID,
                order.items(), order.createdAt(), order.updatedAt());

        assertThat(restored.status()).isEqualTo(OrderStatus.PAID);
        assertThat(restored.id()).isEqualTo(order.id());
        assertThat(restored.totalAmount()).isEqualByComparingTo("399.00");
    }

    @Test
    void onlyCompletedAndCancelledAreTerminal() {
        assertThat(OrderStatus.COMPLETED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.isTerminal()).isTrue();
        assertThat(OrderStatus.PENDING.isTerminal()).isFalse();
        assertThat(OrderStatus.SHIPPED.isTerminal()).isFalse();
    }

    @Test
    void orderItemRejectsBadFields() {
        assertThatThrownBy(() -> OrderItem.create(" ", "机械键盘", BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品 ID 不能为空");
        assertThatThrownBy(() -> OrderItem.create("p1", " ", BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品名称不能为空");
        assertThatThrownBy(() -> OrderItem.create("p1", "机械键盘", null, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价不能为负数");
        assertThatThrownBy(() -> OrderItem.create("p1", "机械键盘", new BigDecimal("-1"), 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价不能为负数");
        assertThatThrownBy(() -> OrderItem.create("p1", "机械键盘", BigDecimal.ONE, 0))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("数量必须为正数");
    }

    @Test
    void shippingAddressRequiresTextAndSixDigitZip() {
        assertThatThrownBy(() -> new ShippingAddress(" ", "杭州市", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("省份不能为空");
        assertThatThrownBy(() -> new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "3100"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮编应为 6 位数字");
        assertThatThrownBy(() -> new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮编应为 6 位数字");
    }

    @Test
    void shippingAddressRejectsEveryBlankPart() {
        // 四个文本字段各有一次校验：只测省份的话，把城市/区县/详情的校验删掉也照样绿
        assertThatThrownBy(() -> new ShippingAddress("浙江省", " ", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("城市不能为空");
        assertThatThrownBy(() -> new ShippingAddress("浙江省", "杭州市", " ", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("区县不能为空");
        assertThatThrownBy(() -> new ShippingAddress("浙江省", "杭州市", "西湖区", " ", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("详细地址不能为空");
    }

    @Test
    void orderItemAcceptsZeroPrice() {
        // 赠品行、补发品行的单价就是 0：边界是「负价才拒」，不是「0 也拒」
        OrderItem item = OrderItem.create("p1", "赠品", BigDecimal.ZERO, 1);

        assertThat(item.unitPrice()).isEqualByComparingTo("0");
        assertThat(item.subtotal()).isEqualByComparingTo("0");
    }

    @Test
    void orderItemRejectsNullFieldsBeforeLookingAtFormat() {
        assertThatThrownBy(() -> OrderItem.create(null, "机械键盘", BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品 ID");
        assertThatThrownBy(() -> OrderItem.create("p1", null, BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品名称");
        assertThatThrownBy(() -> OrderItem.create("p1", "机械键盘", null, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价");
    }

    @Test
    void placeRejectsNullUserAndNullItems() {
        List<OrderItem> items = List.of(OrderItem.create("p1", "机械键盘", BigDecimal.ONE, 1));

        assertThatThrownBy(() -> Order.place(null, ADDRESS, items))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("下单人");
        assertThatThrownBy(() -> Order.place("u1", ADDRESS, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("至少要有一个商品");
        assertThatThrownBy(() -> Order.place("u1", ADDRESS, List.of()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("至少要有一个商品");
    }

    @Test
    void shippingAddressRejectsNullText() {
        assertThatThrownBy(() -> new ShippingAddress(null, "杭州市", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("省份不能为空");
    }

    private Order newOrder() {
        return Order.place("u1", ADDRESS,
                List.of(OrderItem.create("p1", "机械键盘", new BigDecimal("399.00"), 2)));
    }
}
