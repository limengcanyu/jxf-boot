package org.asura.statemachine.service;

import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.persist.InMemoryOrderRepository;
import org.asura.statemachine.persist.OrderStateMachinePersister;
import org.asura.statemachine.exception.DuplicateOrderNoException;
import org.asura.statemachine.exception.IllegalTransitionException;
import org.asura.statemachine.exception.OrderNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.service.StateMachineService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 订单状态流转服务。
 * <p>
 * 三条约束，抄这个模块时请保留：
 * <ol>
 *   <li>状态只在订单表里存一份，状态机是"算出来的"，不额外落一份状态机快照；</li>
 *   <li>转移表只在 {@code OrderStateMachineConfig} 里定义一次，业务代码不许硬编码事件链；</li>
 *   <li>每个订单用完必须 release，否则工厂里缓存的实例只增不减（内存泄漏）。</li>
 * </ol>
 */
@Service
public class OrderStateMachineService {

    private static final Logger log = LoggerFactory.getLogger(OrderStateMachineService.class);

    private final StateMachineService<OrderStatus, OrderEvent> stateMachineService;
    private final OrderStateMachinePersister persister;
    private final InMemoryOrderRepository orderRepository;

    public OrderStateMachineService(StateMachineService<OrderStatus, OrderEvent> stateMachineService,
                                    OrderStateMachinePersister persister,
                                    InMemoryOrderRepository orderRepository) {
        this.stateMachineService = stateMachineService;
        this.persister = persister;
        this.orderRepository = orderRepository;
    }

    public Order create(String orderNo, String createdBy, String remark) {
        if (orderRepository.findByOrderNo(orderNo).isPresent()) {
            throw new DuplicateOrderNoException(orderNo);
        }
        Instant now = Instant.now();
        Order order = new Order(UUID.randomUUID().toString(), orderNo, OrderStatus.CREATED,
                createdBy, remark, now, now);
        Order saved = orderRepository.save(order);
        log.info("订单已创建 orderId={} orderNo={}", saved.orderId(), saved.orderNo());
        return saved;
    }

    public Order get(String orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    public List<Order> findAll() {
        return orderRepository.findAll();
    }

    /**
     * 当前状态下允许执行的事件，直接由状态机的转移表推导，不维护第二份枚举。
     */
    public List<OrderEvent> allowedEvents(String orderId) {
        Order order = get(orderId);
        StateMachine<OrderStatus, OrderEvent> machine = stateMachineService.acquireStateMachine(orderId);
        try {
            persister.restore(machine, orderId);
            return allowedEvents(machine, order.status());
        } finally {
            stateMachineService.releaseStateMachine(orderId);
        }
    }

    public Order sendEvent(String orderId, OrderEvent event) {
        Order order = get(orderId);
        StateMachine<OrderStatus, OrderEvent> machine = stateMachineService.acquireStateMachine(orderId);
        try {
            persister.restore(machine, orderId);
            boolean accepted = machine.sendEvent(event);
            if (!accepted) {
                throw new IllegalTransitionException(order.status(), event, allowedEvents(machine, order.status()));
            }
            persister.persist(machine, orderId);
        } finally {
            stateMachineService.releaseStateMachine(orderId);
        }
        Order updated = get(orderId);
        log.info("订单状态流转 orderId={} event={} status={}", orderId, event, updated.status());
        return updated;
    }

    private List<OrderEvent> allowedEvents(StateMachine<OrderStatus, OrderEvent> machine, OrderStatus status) {
        return machine.getTransitions().stream()
                .filter(transition -> transition.getSource() != null && transition.getSource().getId() == status)
                // 不是每条转移都由事件触发（定时/内部转移没有 trigger），直接取 getTrigger().getEvent() 会 NPE
                .map(transition -> transition.getTrigger() == null ? null : transition.getTrigger().getEvent())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }
}