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
import org.asura.statemachine.exception.StaleOrderStatusException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.StateMachineContext;
import org.springframework.statemachine.access.StateMachineAccessor;
import org.springframework.statemachine.access.StateMachineAccess;
import org.springframework.statemachine.support.DefaultExtendedState;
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
    @DisplayName("persist：restore 之后状态被别的实例推进过，拒绝落地（409），不能把 PAID 盖回 CANCELLED")
    void persistRejectsStaleStatus() {
        repository.save(order("o-1", OrderStatus.CREATED));
        StateMachine<OrderStatus, OrderEvent> machine = machineAt(OrderStatus.CANCELLED);
        DefaultExtendedState extendedState = new DefaultExtendedState();
        // restore 当时读到 CREATED
        extendedState.getVariables().put(OrderStateMachinePersister.RESTORED_STATUS_KEY, OrderStatus.CREATED);
        when(machine.getExtendedState()).thenReturn(extendedState);
        // 期间另一实例把订单付了款
        repository.updateStatus("o-1", OrderStatus.PAID);

        assertThatThrownBy(() -> persister.persist(machine, "o-1"))
                .isInstanceOfSatisfying(StaleOrderStatusException.class, ex -> {
                    assertThat(ex.getExpected()).isEqualTo(OrderStatus.CREATED);
                    assertThat(ex.getActual()).isEqualTo(OrderStatus.PAID);
                    assertThat(ex.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                });
        assertThat(repository.findById("o-1").orElseThrow().status()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("persist：条件更新命中时正常落地，并清掉 ExtendedState 里的快照（下次 acquire 不能复用旧值）")
    void persistConsumesRestoredStatus() {
        repository.save(order("o-1", OrderStatus.CREATED));
        StateMachine<OrderStatus, OrderEvent> machine = machineAt(OrderStatus.PAID);
        DefaultExtendedState extendedState = new DefaultExtendedState();
        extendedState.getVariables().put(OrderStateMachinePersister.RESTORED_STATUS_KEY, OrderStatus.CREATED);
        when(machine.getExtendedState()).thenReturn(extendedState);

        persister.persist(machine, "o-1");

        assertThat(repository.findById("o-1").orElseThrow().status()).isEqualTo(OrderStatus.PAID);
        assertThat(extendedState.getVariables())
                .doesNotContainKey(OrderStateMachinePersister.RESTORED_STATUS_KEY);
    }

    @Test
    @DisplayName("restore：用库里的状态 reset 状态机，并把该状态记进 ExtendedState 备 persist 做条件更新")
    @SuppressWarnings("unchecked")
    void restoreResetsToPersistedState() {
        repository.save(order("o-1", OrderStatus.SHIPPED));
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);
        StateMachineAccessor<OrderStatus, OrderEvent> accessor = mock(StateMachineAccessor.class);
        StateMachineAccess<OrderStatus, OrderEvent> access = mock(StateMachineAccess.class);
        DefaultExtendedState extendedState = new DefaultExtendedState();
        when(machine.getExtendedState()).thenReturn(extendedState);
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
        assertThat(extendedState.getVariables())
                .containsEntry(OrderStateMachinePersister.RESTORED_STATUS_KEY, OrderStatus.SHIPPED);
    }

    @Test
    @DisplayName("restore：订单不存在时原样返回，不碰状态机（由上层报 404）")
    void restoreMissingOrderLeavesMachineUntouched() {
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);

        assertThat(persister.restore(machine, "ghost")).isSameAs(machine);
        verify(machine, never()).getStateMachineAccessor();
    }

    @Test
    @DisplayName("restore：状态机没有 ExtendedState 时照样恢复状态，不因为记录快照而失败")
    void restoreWorksWithoutExtendedState() {
        repository.save(order("o-1", OrderStatus.SHIPPED));
        StateMachine<OrderStatus, OrderEvent> machine = mock(StateMachine.class);
        StateMachineAccessor<OrderStatus, OrderEvent> accessor = mock(StateMachineAccessor.class);
        when(machine.getExtendedState()).thenReturn(null);
        when(machine.getStateMachineAccessor()).thenReturn(accessor);
        doAnswer(invocation -> {
            java.util.function.Consumer<StateMachineAccess<OrderStatus, OrderEvent>> callback =
                    invocation.getArgument(0);
            callback.accept(mock(StateMachineAccess.class));
            return null;
        }).when(accessor).doWithAllRegions(any());

        assertThat(persister.restore(machine, "o-1")).isSameAs(machine);
        verify(accessor).doWithAllRegions(any());
    }

    @Test
    @DisplayName("persist：ExtendedState 里躺的不是订单状态时当作没有快照，退化为按订单是否存在落地")
    void persistIgnoresForeignExtendedStateValue() {
        repository.save(order("o-1", OrderStatus.CREATED));
        StateMachine<OrderStatus, OrderEvent> machine = machineAt(OrderStatus.PAID);
        DefaultExtendedState extendedState = new DefaultExtendedState();
        extendedState.getVariables().put(OrderStateMachinePersister.RESTORED_STATUS_KEY, "CREATED");
        when(machine.getExtendedState()).thenReturn(extendedState);

        persister.persist(machine, "o-1");

        assertThat(repository.findById("o-1").orElseThrow().status()).isEqualTo(OrderStatus.PAID);
    }
}