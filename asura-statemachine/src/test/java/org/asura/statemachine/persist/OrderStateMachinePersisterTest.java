package org.asura.statemachine.persist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import org.asura.statemachine.domain.Order;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.StateMachineContext;
import org.springframework.statemachine.access.StateMachineAccessor;
import org.springframework.statemachine.access.StateMachineAccess;
import org.springframework.statemachine.state.State;

/**
 * 状态机与订单表对齐的两个方向。
 *
 * <p>{@code restore} 是这个模块最容易退化的一处：只写 {@code return stateMachine;} 时一切照跑，
 * 但状态机永远停在 CREATED，已发货的订单还能再触发 PAY。下面直接验证
 * {@code resetStateMachine} 真的被调用，且恢复的是库里的状态。</p>
 */
class OrderStateMachinePersisterTest {

    private final InMemoryOrderRepository repository = new InMemoryOrderRepository();
    private final OrderStateMachinePersister persister = new OrderStateMachinePersister(repository);

    private static Order order(String id, OrderStatus status) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new Order(id, "NO-" + id, status, "alice", null, now, now);
    }

    @SuppressWarnings("unchecked")
    private static StateMachine<OrderStatus, OrderEvent> machineAt(OrderStatus status) {
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);
        State<OrderStatus, OrderEvent> state = mock(State.class);
        when(machine.getState()).thenReturn(state);
        when(state.getId()).thenReturn(status);
        return machine;
    }

    @Test
    @DisplayName("persist：把状态机当前状态写回订单，只改状态")
    void persistWritesCurrentState() {
        repository.save(order("o-1", OrderStatus.CREATED));

        persister.persist(machineAt(OrderStatus.PAID), "o-1");

        Order stored = repository.findById("o-1").orElseThrow();
        assertThat(stored.status()).isEqualTo(OrderStatus.PAID);
        assertThat(stored.orderNo()).isEqualTo("NO-o-1");
    }

    @Test
    @DisplayName("persist：订单不存在时立刻失败，不要静默丢事件")
    void persistMissingOrderFails() {
        assertThatThrownBy(() -> persister.persist(machineAt(OrderStatus.PAID), "ghost"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ghost");
    }

    @Test
    @DisplayName("restore：用库里的状态 reset 状态机（不是从 CREATED 重新开始）")
    @SuppressWarnings("unchecked")
    void restoreResetsToPersistedState() {
        repository.save(order("o-1", OrderStatus.SHIPPED));
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);
        StateMachineAccessor<OrderStatus, OrderEvent> accessor = mock(StateMachineAccessor.class);
        StateMachineAccess<OrderStatus, OrderEvent> access = mock(StateMachineAccess.class);
        when(machine.getStateMachineAccessor()).thenReturn(accessor);
        // doWithAllRegions 收的是 Consumer<StateMachineAccess>：执行它，让 persister 的
        // lambda 体自己把 context 交给我们的 mock，才能捕获到真实参数
        doAnswer(invocation -> {
            java.util.function.Consumer<StateMachineAccess<OrderStatus, OrderEvent>> callback =
                    invocation.getArgument(0);
            callback.accept(access);
            return null;
        }).when(accessor).doWithAllRegions(any());

        StateMachine<OrderStatus, OrderEvent> returned = persister.restore(machine, "o-1");

        assertThat(returned).isSameAs(machine);
        ArgumentCaptor<StateMachineContext<OrderStatus, OrderEvent>> captor =
                ArgumentCaptor.forClass(StateMachineContext.class);
        verify(access).resetStateMachine(captor.capture());
        assertThat(captor.getValue().getState()).isEqualTo(OrderStatus.SHIPPED);
    }

    @Test
    @DisplayName("restore：订单不存在时原样返回，不碰状态机（由上层报 404）")
    void restoreMissingOrderLeavesMachineUntouched() {
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);

        assertThat(persister.restore(machine, "ghost")).isSameAs(machine);
        verify(machine, never()).getStateMachineAccessor();
    }
}