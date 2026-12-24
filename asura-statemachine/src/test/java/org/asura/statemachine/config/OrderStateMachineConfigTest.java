package org.asura.statemachine.config;

import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.statemachine.config.StateMachineFactory;
import org.springframework.statemachine.service.DefaultStateMachineService;
import org.springframework.statemachine.service.StateMachineService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 只钉一件事：{@code stateMachineService} 这个 @Bean 真的把工厂包进去了。
 *
 * <p>spring-statemachine 4.x 不再自动注册 {@link StateMachineService}（3.x 会），所以这个方法返回 null
 * 时容器照样启动成功——直到第一次按 orderId 取状态机才 NPE。这种"启动没问题、用时才炸"的 bean
 * 必须有一条直接叫它的测试。</p>
 */
class OrderStateMachineConfigTest {

    @Test
    @DisplayName("stateMachineService 返回可用实例而不是 null")
    void stateMachineServiceIsWired() {
        StateMachineFactory<OrderStatus, OrderEvent> factory = mock(StateMachineFactory.class);

        StateMachineService<OrderStatus, OrderEvent> service = new OrderStateMachineConfig().stateMachineService(factory);

        assertThat(service).isInstanceOf(DefaultStateMachineService.class);
    }
}