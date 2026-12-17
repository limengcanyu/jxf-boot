package org.asura.statemachine.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 业务异常都携带 HTTP 状态：web 层据此翻译，不用在 catch 里写 if-else 猜语义。
 *
 * <p>{@code IllegalTransitionException} 还额外带"当前能做什么"，这是前端渲染按钮的依据，
 * 必须是不可变副本——否则调用方一改列表，异常对象里的内容就跟着变了。</p>
 */
class OrderExceptionsTest {

    @Test
    @DisplayName("订单不存在：404，消息里带 orderId")
    void notFound() {
        OrderNotFoundException exception = new OrderNotFoundException("o-1");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).contains("o-1");
        assertThat(exception.getOrderId()).isEqualTo("o-1");
    }

    @Test
    @DisplayName("订单号重复：409，不是 400（请求本身合法，是冲突）")
    void duplicateOrderNo() {
        DuplicateOrderNoException exception = new DuplicateOrderNoException("NO-1");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getMessage()).contains("NO-1");
    }

    @Test
    @DisplayName("未知事件：400，是调用方传错了值")
    void unknownEvent() {
        UnknownEventException exception = new UnknownEventException("TELEPORT");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(exception.getMessage()).contains("TELEPORT");
    }

    @Test
    @DisplayName("非法流转：409，保留当前状态、被拒事件与可执行事件")
    void illegalTransition() {
        List<OrderEvent> allowed = new ArrayList<>(List.of(OrderEvent.PAY, OrderEvent.CANCEL));

        IllegalTransitionException exception =
                new IllegalTransitionException(OrderStatus.CREATED, OrderEvent.SHIP, allowed);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getCurrentStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(exception.getEvent()).isEqualTo(OrderEvent.SHIP);
        assertThat(exception.getAllowedEvents()).containsExactly(OrderEvent.PAY, OrderEvent.CANCEL);

        // 外部改原列表，异常里的副本不受影响
        allowed.clear();
        assertThat(exception.getAllowedEvents()).containsExactly(OrderEvent.PAY, OrderEvent.CANCEL);
        assertThatThrownBy(() -> exception.getAllowedEvents().add(OrderEvent.REFUND))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("状态已被并发推进：409，消息里同时带期望状态与实际状态")
    void staleStatus() {
        StaleOrderStatusException exception =
                new StaleOrderStatusException("o-1", OrderStatus.CREATED, OrderStatus.PAID);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getOrderId()).isEqualTo("o-1");
        assertThat(exception.getExpected()).isEqualTo(OrderStatus.CREATED);
        assertThat(exception.getActual()).isEqualTo(OrderStatus.PAID);
        assertThat(exception.getMessage()).contains("o-1").contains("CREATED").contains("PAID");
    }
}