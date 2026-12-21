package org.asura.statemachine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.exception.DuplicateOrderNoException;
import org.asura.statemachine.exception.IllegalTransitionException;
import org.asura.statemachine.exception.OrderNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 状态流转的真实行为：<b>起一个上下文，用真状态机</b>。
 *
 * <p>为什么不用 mock：这个类的全部价值就在于"转移表 + 持久化 + acquire/release"三者协作，
 * mock 掉任何一环，剩下的只是自己验证自己。仓储是内存实现，每个用例用唯一订单号隔离。</p>
 */
@SpringBootTest
class OrderStateMachineServiceTest {

    @Autowired
    private OrderStateMachineService service;

    private String uniqueOrderNo() {
        return "NO-" + UUID.randomUUID();
    }

    @Test
    @DisplayName("创建：服务端生成 orderId，状态固定 CREATED，时间戳由服务端给")
    void createAssignsServerSideFields() {
        Order order = service.create(uniqueOrderNo(), "alice", "备注");

        assertThat(order.orderId()).isNotBlank();
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.createdAt()).isEqualTo(order.updatedAt());
        assertThat(service.get(order.orderId()).orderNo()).isEqualTo(order.orderNo());
    }

    @Test
    @DisplayName("创建：订单号重复是 409 语义，不是覆盖已有订单")
    void createRejectsDuplicateOrderNo() {
        String orderNo = uniqueOrderNo();
        Order first = service.create(orderNo, "alice", null);

        assertThatThrownBy(() -> service.create(orderNo, "bob", null))
                .isInstanceOf(DuplicateOrderNoException.class);

        assertThat(service.get(first.orderId()).createdBy()).isEqualTo("alice");
    }

    @Test
    @DisplayName("创建：订单号首尾空白先归一化，\" NO-1 \" 与 \"NO-1\" 是同一个订单号")
    void createTrimsOrderNoSoWhitespaceCannotBypassUniqueness() {
        String orderNo = uniqueOrderNo();
        Order first = service.create("  " + orderNo + "  ", "alice", null);

        assertThat(first.orderNo()).isEqualTo(orderNo);
        // 归一化之后再进唯一索引：带空格那条与干净那条撞在一起，第二个请求必须 409 而不是又下一单
        assertThatThrownBy(() -> service.create(orderNo, "bob", null))
                .isInstanceOf(DuplicateOrderNoException.class);
    }

    @Test
    @DisplayName("创建：createdBy/remark 全空白视为未填（null），不留一串空格进库和响应")
    void createTreatsBlankTextAsAbsent() {
        Order order = service.create(uniqueOrderNo(), "   ", "   ");

        assertThat(order.createdBy()).isNull();
        assertThat(order.remark()).isNull();
    }

    @Test
    @DisplayName("查询不存在的订单 → OrderNotFoundException（web 层翻成 404）")
    void getMissing() {
        assertThatThrownBy(() -> service.get("not-exists"))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    @DisplayName("可执行事件由转移表推导：CREATED 只有 PAY/CANCEL")
    void allowedEventsAtCreated() {
        Order order = service.create(uniqueOrderNo(), "alice", null);

        assertThat(service.allowedEvents(order.orderId()))
                .containsExactlyInAnyOrder(OrderEvent.PAY, OrderEvent.CANCEL);
    }

    @Test
    @DisplayName("PAY 之后状态落库，可执行事件换成 SHIP/REFUND（不再有 CANCEL）")
    void payMovesToPaid() {
        Order order = service.create(uniqueOrderNo(), "alice", null);

        Order paid = service.sendEvent(order.orderId(), OrderEvent.PAY);

        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.PAID);
        assertThat(service.allowedEvents(order.orderId()))
                .containsExactlyInAnyOrder(OrderEvent.SHIP, OrderEvent.REFUND);
    }

    @Test
    @DisplayName("非法流转：异常里带当前状态与被拒事件，供 web 层回 409 明细")
    void illegalTransitionCarriesContext() {
        Order order = service.create(uniqueOrderNo(), "alice", null);

        assertThatThrownBy(() -> service.sendEvent(order.orderId(), OrderEvent.SHIP))
                .isInstanceOfSatisfying(IllegalTransitionException.class, ex -> {
                    assertThat(ex.getCurrentStatus()).isEqualTo(OrderStatus.CREATED);
                    assertThat(ex.getEvent()).isEqualTo(OrderEvent.SHIP);
                    assertThat(ex.getAllowedEvents()).containsExactlyInAnyOrder(
                            OrderEvent.PAY, OrderEvent.CANCEL);
                });

        // 被拒事件不能悄悄改状态
        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    @DisplayName("状态是持久的：同一订单连续两次 PAY，第二次必须被拒（restore 真的生效）")
    void stateSurvivesAcrossAcquires() {
        Order order = service.create(uniqueOrderNo(), "alice", null);
        service.sendEvent(order.orderId(), OrderEvent.PAY);

        assertThatThrownBy(() -> service.sendEvent(order.orderId(), OrderEvent.PAY))
                .isInstanceOf(IllegalTransitionException.class);
        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("终态：走完 COMPLETE 后没有任何可执行事件，再发事件一律拒绝")
    void terminalStateRejectsEverything() {
        Order order = service.create(uniqueOrderNo(), "alice", null);
        for (OrderEvent event : List.of(OrderEvent.PAY, OrderEvent.SHIP,
                OrderEvent.DELIVER, OrderEvent.COMPLETE)) {
            service.sendEvent(order.orderId(), event);
        }

        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(service.allowedEvents(order.orderId())).isEmpty();
        assertThatThrownBy(() -> service.sendEvent(order.orderId(), OrderEvent.CANCEL))
                .isInstanceOf(IllegalTransitionException.class);
    }

    @Test
    @DisplayName("取消与退款是两条独立出口：PAID 可以退，CREATED 只能取消")
    void cancelAndRefundRoutes() {
        Order cancelled = service.create(uniqueOrderNo(), "alice", null);
        assertThat(service.sendEvent(cancelled.orderId(), OrderEvent.CANCEL).status())
                .isEqualTo(OrderStatus.CANCELLED);

        Order refunded = service.create(uniqueOrderNo(), "alice", null);
        service.sendEvent(refunded.orderId(), OrderEvent.PAY);
        assertThat(service.sendEvent(refunded.orderId(), OrderEvent.REFUND).status())
                .isEqualTo(OrderStatus.REFUNDED);
    }

    @Test
    @DisplayName("已付款订单没有 CANCEL 出口：只能退款，否则对账时分不清钱要不要退")
    void paidOrderCannotBeCancelled() {
        Order order = service.create(uniqueOrderNo(), "alice", null);
        service.sendEvent(order.orderId(), OrderEvent.PAY);

        assertThatThrownBy(() -> service.sendEvent(order.orderId(), OrderEvent.CANCEL))
                .isInstanceOfSatisfying(IllegalTransitionException.class, ex -> {
                    assertThat(ex.getCurrentStatus()).isEqualTo(OrderStatus.PAID);
                    assertThat(ex.getAllowedEvents())
                            .containsExactlyInAnyOrder(OrderEvent.SHIP, OrderEvent.REFUND);
                });
        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("创建：orderNo 为 null/空白时在服务端就拒绝，不要等 putIfAbsent 抛 NPE")
    void createRejectsBlankOrderNo() {
        assertThatThrownBy(() -> service.create(null, "alice", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
        assertThatThrownBy(() -> service.create("   ", "alice", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
    }

    @Test
    @DisplayName("findAll 至少包含刚创建的订单（排序由仓储保证）")
    void findAllContainsCreated() {
        Order order = service.create(uniqueOrderNo(), "alice", null);

        assertThat(service.findAll()).extracting(Order::orderId).contains(order.orderId());
    }

    @Test
    @DisplayName("并发对同一订单发 PAY：只有一次成功，其余必须被拒且状态只推进一次")
    void concurrentPayOnlyOneSucceeds() throws Exception {
        Order order = service.create(uniqueOrderNo(), "alice", null);

        List<Object> outcomes = runConcurrently(8, () -> {
            try {
                return service.sendEvent(order.orderId(), OrderEvent.PAY);
            } catch (IllegalTransitionException ex) {
                return ex;
            }
        });

        assertThat(outcomes).filteredOn(Order.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(IllegalTransitionException.class::isInstance).hasSize(7);
        assertThat(service.get(order.orderId()).status()).isEqualTo(OrderStatus.PAID);
        assertThat(service.allowedEvents(order.orderId()))
                .containsExactlyInAnyOrder(OrderEvent.SHIP, OrderEvent.REFUND);
    }

    @Test
    @DisplayName("并发用同一个订单号创建：只能落一单，其余是 409 语义")
    void concurrentCreateSameOrderNoKeepsOne() throws Exception {
        String orderNo = uniqueOrderNo();

        List<Object> outcomes = runConcurrently(8, () -> {
            try {
                return service.create(orderNo, "alice", null);
            } catch (DuplicateOrderNoException ex) {
                return ex;
            }
        });

        assertThat(outcomes).filteredOn(Order.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(DuplicateOrderNoException.class::isInstance).hasSize(7);
        assertThat(service.findAll()).filteredOn(o -> o.orderNo().equals(orderNo)).hasSize(1);
    }

    /** 让所有线程尽量同时发力，避免"第一个跑完才开始第二个"把并发问题掩盖掉。 */
    private static <T> List<T> runConcurrently(int threads, java.util.concurrent.Callable<T> task)
            throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<T>> futures = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<T> future : futures) {
                results.add(future.get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
