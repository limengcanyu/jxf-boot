package org.asura.restful.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
        // 每次流转都要刷新 updatedAt，否则"最后更新时间"永远停在创建那一刻
        assertThat(storedOrder(order.id()).getUpdatedAt()).isNotEqualTo(storedOrder(order.id()).getCreatedAt());
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<String, org.asura.restful.entity.Order> storage() {
        return (java.util.Map<String, org.asura.restful.entity.Order>)
                ReflectionTestUtils.getField(service, "orderStorage");
    }

    private org.asura.restful.entity.Order storedOrder(String id) {
        return storage().get(id);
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
        // 未知字段不再静默回落成 createdAt（见 UserServiceImplTest 同条用例的说明）
        assertThatThrownBy(() -> orderNos("unknown", "asc"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的排序字段: unknown")
                .hasMessageContaining("totalAmount");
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

    @Test
    @DisplayName("并发打同一张订单：不允许出现「先取消、又变已支付」")
    void concurrentStatusUpdatesDoNotResurrectCancelledOrder() throws Exception {
        // 一张待支付订单并发收到「已支付」和「已取消」两种请求。串行语义下只有两种结局：
        // 取消先到 → 已支付全部被终态拒绝；支付先到 → 随后取消，最终必是已取消。
        // 也就是说，最终是「已支付」时，绝不可能是取消已经生效之后又改回来的。
        // 旧实现是 读状态→查白名单→写状态 三步各自独立，两个线程可能同时读到 0，
        // 一个写 -1、一个写 1，最终停在「已支付」而取消请求也回了 200。
        //
        // 诚实说明：这条断言在旧实现上**不一定**会红——窗口只有"读到状态"到"写入状态"
        // 之间几十纳秒，30 轮 × 16 线程在单机纯内存下打不中（实测旧代码 1 轮通过）。
        // 真正的证据是真实端口 16 并发连打 3 轮，出现过成功值集合 {1, -1}、最终 -1。
        // 留在这里是当语义不变量用：将来若有人拆掉锁、又在链路上加了任何阻塞，
        // 它会立刻变成红的。
        int rounds = 30;
        int threads = 16;
        List<String> violations = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < rounds; round++) {
                OrderResponse order = create("9.90");
                CountDownLatch start = new CountDownLatch(1);
                CountDownLatch done = new CountDownLatch(threads);
                List<Integer> accepted = java.util.Collections.synchronizedList(new ArrayList<>());
                for (int i = 0; i < threads; i++) {
                    int wanted = (i % 2 == 0) ? 1 : -1;
                    pool.execute(() -> {
                        try {
                            start.await();
                            accepted.add(service.updateOrder(order.id(), wanted).status());
                        } catch (BusinessException ignored) {
                            // 被状态机拒绝是正常结果
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();

                int finalStatus = service.getOrderById(order.id()).status();
                assertThat(finalStatus).isIn(1, -1);
                if (finalStatus == 1 && accepted.contains(-1)) {
                    violations.add("第 " + round + " 轮：最终已支付，但取消请求也成功了 " + accepted);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(violations).as("取消生效后订单又被改成已支付，说明状态机的校验与写入不是原子的").isEmpty();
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