package org.asura.statemachine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.asura.statemachine.persist.InMemoryOrderRepository;
import org.asura.statemachine.persist.OrderStateMachinePersister;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.service.StateMachineService;
import org.springframework.statemachine.state.State;
import org.springframework.statemachine.transition.Transition;
import org.springframework.statemachine.trigger.Trigger;

/**
 * 可执行事件的推导在"非事件触发"的转移上不能崩。
 *
 * <p>这一条是纯防御：真实配置里每条转移都带事件，所以线上走不到；但状态机后续若加入
 * 定时转移或内部转移，{@code getTrigger()} 会是 null，原实现直接 {@code .getEvent()} 就是 NPE——
 * 表现为"某个订单查询可执行事件时 500"。</p>
 */
class OrderStateMachineAllowedEventsTest {

    @SuppressWarnings("unchecked")
    private final StateMachineService<OrderStatus, OrderEvent> stateMachineService = mock(StateMachineService.class);
    private final OrderStateMachinePersister persister = mock(OrderStateMachinePersister.class);
    private final InMemoryOrderRepository repository = new InMemoryOrderRepository();
    private final OrderStateMachineService service =
            new OrderStateMachineService(stateMachineService, persister, repository);

    @SuppressWarnings("unchecked")
    private static Transition<OrderStatus, OrderEvent> transition(OrderStatus source, OrderEvent event) {
        Transition<OrderStatus, OrderEvent> transition = mock(Transition.class);
        State<OrderStatus, OrderEvent> state = mock(State.class);
        when(state.getId()).thenReturn(source);
        when(transition.getSource()).thenReturn(state);
        if (event == null) {
            when(transition.getTrigger()).thenReturn(null);
        } else {
            Trigger<OrderStatus, OrderEvent> trigger = mock(Trigger.class);
            when(trigger.getEvent()).thenReturn(event);
            when(transition.getTrigger()).thenReturn(trigger);
        }
        return transition;
    }

    @Test
    @DisplayName("没有 trigger 的转移被跳过，其余事件照常返回")
    void skipsTransitionsWithoutTrigger() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        repository.save(new Order("o-1", "NO-1", OrderStatus.CREATED, "alice", null, now, now));

        // 先把 transitions 建好再 stub：在 thenReturn(...) 的参数里继续 stub 别的 mock，
        // Mockito 会报 UnfinishedStubbing
        List<Transition<OrderStatus, OrderEvent>> transitions = List.of(
                transition(OrderStatus.CREATED, null),           // 定时/内部转移
                transition(OrderStatus.CREATED, OrderEvent.PAY),
                transition(OrderStatus.CREATED, OrderEvent.PAY),  // 重复事件要去重
                transition(OrderStatus.CREATED, OrderEvent.CANCEL),
                transition(OrderStatus.PAID, OrderEvent.SHIP));   // 源状态不匹配
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);
        when(machine.getTransitions()).thenReturn(transitions);
        when(stateMachineService.acquireStateMachine("o-1")).thenReturn(machine);

        assertThat(service.allowedEvents("o-1"))
                .containsExactly(OrderEvent.PAY, OrderEvent.CANCEL);

        // 无论成功与否都要归还实例，否则工厂缓存只增不减
        verify(stateMachineService).releaseStateMachine("o-1");
    }
}