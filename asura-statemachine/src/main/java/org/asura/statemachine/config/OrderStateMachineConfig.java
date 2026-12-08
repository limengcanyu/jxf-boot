package org.asura.statemachine.config;

import org.asura.statemachine.domain.OrderEvent;
import org.asura.statemachine.domain.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.statemachine.config.EnableStateMachineFactory;
import org.springframework.statemachine.config.EnumStateMachineConfigurerAdapter;
import org.springframework.statemachine.config.StateMachineFactory;
import org.springframework.statemachine.config.builders.StateMachineConfigurationConfigurer;
import org.springframework.statemachine.config.builders.StateMachineStateConfigurer;
import org.springframework.statemachine.config.builders.StateMachineTransitionConfigurer;
import org.springframework.statemachine.service.DefaultStateMachineService;
import org.springframework.statemachine.service.StateMachineService;

import java.util.EnumSet;

/**
 * 订单状态机定义。这里是全模块唯一的"转移表"，不要在别处（尤其是业务代码里）再抄一遍。
 * <p>
 * 用 Factory 而不是单例状态机：一张状态机实例只服务一个订单，Factory 按 orderId 创建实例。
 */
@Configuration
@EnableStateMachineFactory
public class OrderStateMachineConfig extends EnumStateMachineConfigurerAdapter<OrderStatus, OrderEvent> {

    private static final Logger log = LoggerFactory.getLogger(OrderStateMachineConfig.class);

    @Override
    public void configure(StateMachineConfigurationConfigurer<OrderStatus, OrderEvent> config) throws Exception {
        config.withConfiguration()
                .autoStartup(true);
    }

    @Override
    public void configure(StateMachineStateConfigurer<OrderStatus, OrderEvent> states) throws Exception {
        states.withStates()
                .initial(OrderStatus.CREATED)
                // 状态入口动作：把"付了钱要干什么"（记账、发通知）挂在状态上，而不是散落在各个 if 里
                .state(OrderStatus.PAID, context -> log.info("订单已支付 orderId={}", context.getStateMachine().getId()))
                .states(EnumSet.of(
                        OrderStatus.SHIPPED,
                        OrderStatus.DELIVERED,
                        OrderStatus.COMPLETED,
                        OrderStatus.CANCELLED,
                        OrderStatus.REFUNDED))
                // 终态：到达后状态机自动停止，后续事件一律不再接受
                .end(OrderStatus.COMPLETED)
                .end(OrderStatus.CANCELLED)
                .end(OrderStatus.REFUNDED);
    }

    @Override
    public void configure(StateMachineTransitionConfigurer<OrderStatus, OrderEvent> transitions) throws Exception {
        transitions
                .withExternal()
                .source(OrderStatus.CREATED).target(OrderStatus.PAID).event(OrderEvent.PAY)
                .and().withExternal()
                .source(OrderStatus.PAID).target(OrderStatus.SHIPPED).event(OrderEvent.SHIP)
                .and().withExternal()
                .source(OrderStatus.SHIPPED).target(OrderStatus.DELIVERED).event(OrderEvent.DELIVER)
                .and().withExternal()
                .source(OrderStatus.DELIVERED).target(OrderStatus.COMPLETED).event(OrderEvent.COMPLETE)
                .and().withExternal()
                .source(OrderStatus.CREATED).target(OrderStatus.CANCELLED).event(OrderEvent.CANCEL)
                .and().withExternal()
                .source(OrderStatus.PAID).target(OrderStatus.CANCELLED).event(OrderEvent.CANCEL)
                .and().withExternal()
                .source(OrderStatus.PAID).target(OrderStatus.REFUNDED).event(OrderEvent.REFUND);
    }

    /**
     * spring-statemachine 4.x 不再自动注册 StateMachineService（3.x 有），必须自己声明。
     * 它是"按 machineId 取用 + 用完释放"的正确入口；直接用 Factory 取实例会一路缓存下去无法释放。
     */
    @Bean
    public StateMachineService<OrderStatus, OrderEvent> stateMachineService(
            StateMachineFactory<OrderStatus, OrderEvent> stateMachineFactory) {
        return new DefaultStateMachineService<>(stateMachineFactory);
    }
}