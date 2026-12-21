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
import org.springframework.statemachine.state.State;
import org.springframework.statemachine.transition.Transition;
import org.springframework.statemachine.trigger.Trigger;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 订单状态流转服务。
 * <p>
 * 四条约束，抄这个模块时请保留：
 * <ol>
 *   <li>状态只在订单表里存一份，状态机是"算出来的"，不额外落一份状态机快照；</li>
 *   <li>转移表只在 {@code OrderStateMachineConfig} 里定义一次，业务代码不许硬编码事件链；</li>
 *   <li>每个订单用完必须 release，否则工厂里缓存的实例只增不减（内存泄漏）；</li>
 *   <li>同一个 orderId 的"取实例 → restore → 发事件 → persist"必须串行，
 *       见 {@link #withOrderLock}：工厂按 machineId 缓存实例，两个请求拿到的是同一个
 *       {@link StateMachine} 对象，并发发事件会双双成功（同一笔支付被记两次）。</li>
 * </ol>
 */
@Service
public class OrderStateMachineService {

    private static final Logger log = LoggerFactory.getLogger(OrderStateMachineService.class);

    /** 分段锁数量：2 的幂，够挡住单机并发，又不随订单数增长（无需清理，不会泄漏）。 */
    private static final int LOCK_STRIPES = 64;

    private final StateMachineService<OrderStatus, OrderEvent> stateMachineService;
    private final OrderStateMachinePersister persister;
    private final InMemoryOrderRepository orderRepository;
    private final Object[] orderLocks = new Object[LOCK_STRIPES];

    public OrderStateMachineService(StateMachineService<OrderStatus, OrderEvent> stateMachineService,
                                    OrderStateMachinePersister persister,
                                    InMemoryOrderRepository orderRepository) {
        this.stateMachineService = stateMachineService;
        this.persister = persister;
        this.orderRepository = orderRepository;
        for (int i = 0; i < LOCK_STRIPES; i++) {
            orderLocks[i] = new Object();
        }
    }

    public Order create(String orderNo, String createdBy, String remark) {
        // 订单号是唯一索引键：null/空白会让 ConcurrentHashMap.putIfAbsent 直接 NPE（真实库则是
        // "唯一索引放过一堆 NULL"）。HTTP 层有 @NotBlank，这里兜的是 public API 的其它调用方。
        //
        // 必须先 trim 再判空再当键用。@NotBlank 只拦"全空白"，" SM-001 " 是合法字符串：
        // 不 trim 就会和 "SM-001" 同时存在于索引里，客户端多打一个空格就下了两个订单、
        // 扣两次款，而唯一索引一点没起作用（真实库里两边是两条不同的索引值，同样挡不住）。
        // 归一化只做首尾空白，不做大小写折叠——那是业务规则，不该由服务私自决定。
        String normalizedOrderNo = normalise(orderNo);
        if (normalizedOrderNo == null) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        Instant now = Instant.now();
        Order order = new Order(UUID.randomUUID().toString(), normalizedOrderNo, OrderStatus.CREATED,
                normalise(createdBy), normalise(remark), now, now);
        // 先查再存会放过并发重复（两个请求都查到"不存在"），交给仓储做原子占位
        Order saved = orderRepository.saveIfOrderNoAbsent(order)
                .orElseThrow(() -> new DuplicateOrderNoException(normalizedOrderNo));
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
        return withOrderLock(orderId, () -> {
            Order order = get(orderId);
            StateMachine<OrderStatus, OrderEvent> machine = stateMachineService.acquireStateMachine(orderId);
            try {
                persister.restore(machine, orderId);
                return allowedEvents(machine, order.status());
            } finally {
                stateMachineService.releaseStateMachine(orderId);
            }
        });
    }

    public Order sendEvent(String orderId, OrderEvent event) {
        Order updated = withOrderLock(orderId, () -> {
            // 状态必须在锁内读：锁外读到的 status 可能已经被别的请求推进
            Order order = get(orderId);
            StateMachine<OrderStatus, OrderEvent> machine = stateMachineService.acquireStateMachine(orderId);
            try {
                persister.restore(machine, orderId);
                if (!machine.sendEvent(event)) {
                    throw new IllegalTransitionException(order.status(), event,
                            allowedEvents(machine, order.status()));
                }
                persister.persist(machine, orderId);
            } finally {
                stateMachineService.releaseStateMachine(orderId);
            }
            return get(orderId);
        });
        log.info("订单状态流转 orderId={} event={} status={}", orderId, event, updated.status());
        return updated;
    }

    /**
     * 同 orderId 串行执行。用固定数量的分段锁而不是 {@code ConcurrentHashMap<orderId, Lock>}：
     * 后者要在没人排队时才敢删条目，删早了会让两个线程各拿一把锁同时进入。
     */
    private <T> T withOrderLock(String orderId, java.util.function.Supplier<T> action) {
        Object lock = orderLocks[Math.floorMod(Objects.hashCode(orderId), LOCK_STRIPES)];
        synchronized (lock) {
            return action.get();
        }
    }

    /**
     * 首尾空白归一化：全空白视为未填（返回 null），其余去掉首尾空白。
     * <p>
     * 只处理空白，不做大小写折叠、不做全角转半角——那些都是业务规则，服务层不该替调用方决定。
     */
    static String normalise(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 由转移表反推"当前状态能发哪些事件"。
     * <p>
     * 两处 null 都要容错：不是每条转移都有源状态（入口/内部转移），也不是每条都由事件触发
     * （定时转移没有 trigger），直接 {@code getSource().getId()}/{@code getTrigger().getEvent()} 都会 NPE。
     * 这里刻意用 {@link Optional} 表达而不是三元 + if，判断逻辑一行一个语义，也没有不可达分支。
     */
    private List<OrderEvent> allowedEvents(StateMachine<OrderStatus, OrderEvent> machine, OrderStatus status) {
        return machine.getTransitions().stream()
                .filter(transition -> startsFrom(transition, status))
                .map(Transition::getTrigger)
                .filter(Objects::nonNull)
                .map(Trigger::getEvent)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private static boolean startsFrom(Transition<OrderStatus, OrderEvent> transition, OrderStatus status) {
        return Optional.ofNullable(transition.getSource())
                .map(State::getId)
                .filter(status::equals)
                .isPresent();
    }
}