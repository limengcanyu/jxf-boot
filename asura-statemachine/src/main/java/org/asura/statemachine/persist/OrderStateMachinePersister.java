package org.asura.statemachine.persist;

import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.exception.StaleOrderStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.StateMachineContext;
import org.springframework.statemachine.persist.StateMachinePersister;
import org.springframework.statemachine.support.DefaultStateMachineContext;
import org.springframework.stereotype.Component;

/**
 * 状态机持久化：把"状态机当前在哪"和订单表对齐。
 * <p>
 * 关键点：{@link #restore} 必须真正调用 {@code resetStateMachine}，否则状态机总是从 CREATED 重新开始，
 * 表现为"已发货的订单还能再触发 PAY"。旧实现里 restore 直接 return，等于没有持久化。
 * <p>
 * 第二个关键点：{@link #persist} 要按"restore 时读到的状态"做条件更新。只写"目标状态"的话，
 * 两个实例各自 restore 到 CREATED，A 付完款写 PAID，B 随后把 CREATED→CANCELLED 落地，
 * 已付款订单被打回 CANCELLED，钱和状态对不上。restore 把读到的状态放进 {@code ExtendedState}，
 * persist 取出做 CAS；对不上就抛 {@link StaleOrderStatusException}（409），而不是静默覆盖。
 * <p>
 * 真实项目里可以把 {@link StateMachineContext} 序列化进一张 STATE_MACHINE 表（多实例部署必需），
 * 这里刻意不存第二份状态：订单状态就是唯一事实来源，避免两边不一致。
 */
@Component
public class OrderStateMachinePersister implements StateMachinePersister<OrderStatus, OrderEvent, String> {

    private static final Logger log = LoggerFactory.getLogger(OrderStateMachinePersister.class);

    /** restore 读到的状态，persist 时作为条件更新的"期望值"；用完即删，避免下次 acquire 误用上一次的快照。 */
    static final String RESTORED_STATUS_KEY = "asura.statemachine.restoredStatus";

    private final InMemoryOrderRepository orderRepository;

    public OrderStateMachinePersister(InMemoryOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public void persist(StateMachine<OrderStatus, OrderEvent> stateMachine, String orderId) {
        OrderStatus target = stateMachine.getState().getId();
        OrderStatus expected = takeRestoredStatus(stateMachine);
        // expected 为空只有一种情况：没经过 restore（当时订单就不存在）。此时无从做条件更新，
        // 退化为"订单存在才写"——订单真不存在照样立刻失败，不会静默丢事件。
        var updated = expected == null
                ? orderRepository.updateStatus(orderId, target)
                : orderRepository.updateStatusIfMatches(orderId, expected, target);
        if (updated.isEmpty()) {
            OrderStatus actual = orderRepository.findById(orderId).map(order -> order.status()).orElse(null);
            if (actual == null) {
                throw new IllegalStateException("订单不存在，无法持久化状态机：" + orderId);
            }
            log.warn("状态已被并发推进，拒绝落地 orderId={} expected={} actual={} target={}",
                    orderId, expected, actual, target);
            throw new StaleOrderStatusException(orderId, expected, actual);
        }
        log.debug("状态机已持久化 orderId={} status={}", orderId, target);
    }

    @Override
    public StateMachine<OrderStatus, OrderEvent> restore(StateMachine<OrderStatus, OrderEvent> stateMachine, String orderId) {
        OrderStatus saved = orderRepository.findById(orderId)
                .map(order -> order.status())
                .orElse(null);
        if (saved == null) {
            return stateMachine;
        }
        StateMachineContext<OrderStatus, OrderEvent> context =
                new DefaultStateMachineContext<>(saved, null, null, null);
        stateMachine.getStateMachineAccessor().doWithAllRegions(access -> access.resetStateMachine(context));
        rememberRestoredStatus(stateMachine, saved);
        log.debug("状态机已恢复到 orderId={} status={}", orderId, saved);
        return stateMachine;
    }

    private static void rememberRestoredStatus(StateMachine<OrderStatus, OrderEvent> stateMachine, OrderStatus status) {
        if (stateMachine.getExtendedState() == null) {
            // 纯 mock 的 StateMachine 没有 ExtendedState；真实实例一定有
            return;
        }
        stateMachine.getExtendedState().getVariables().put(RESTORED_STATUS_KEY, status);
    }

    private static OrderStatus takeRestoredStatus(StateMachine<OrderStatus, OrderEvent> stateMachine) {
        if (stateMachine.getExtendedState() == null) {
            return null;
        }
        Object restored = stateMachine.getExtendedState().getVariables().remove(RESTORED_STATUS_KEY);
        return restored instanceof OrderStatus status ? status : null;
    }
}