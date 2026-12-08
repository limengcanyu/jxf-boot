package org.asura.statemachine.persist;

import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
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
 * 真实项目里可以把 {@link StateMachineContext} 序列化进一张 STATE_MACHINE 表（多实例部署必需），
 * 这里刻意不存第二份状态：订单状态就是唯一事实来源，避免两边不一致。
 */
@Component
public class OrderStateMachinePersister implements StateMachinePersister<OrderStatus, OrderEvent, String> {

    private static final Logger log = LoggerFactory.getLogger(OrderStateMachinePersister.class);

    private final InMemoryOrderRepository orderRepository;

    public OrderStateMachinePersister(InMemoryOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public void persist(StateMachine<OrderStatus, OrderEvent> stateMachine, String orderId) {
        OrderStatus current = stateMachine.getState().getId();
        orderRepository.updateStatus(orderId, current)
                .orElseThrow(() -> new IllegalStateException("订单不存在，无法持久化状态机：" + orderId));
        log.debug("状态机已持久化 orderId={} status={}", orderId, current);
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
        log.debug("状态机已恢复到 orderId={} status={}", orderId, saved);
        return stateMachine;
    }
}