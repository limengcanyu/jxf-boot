package org.asura.rabbitmq.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 在自动配置的 {@link RabbitTemplate} 上挂 mandatory + confirm/returns 回调。
 * <p>
 * 三个开关缺一不可：没有 mandatory 消息被退回时 broker 不吭声，没有 returns 回调就看不到退回，
 * 没有 confirm 就只能"发出去就当成功"。这里把它们钉住，防止有人"顺手 new 一个模板"绕开这段配置。
 */
class RabbitTemplateConfigTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);

    @Test
    @DisplayName("必须开 mandatory，否则路由不到的消息会被静默丢弃")
    void enablesMandatory() {
        new RabbitTemplateConfig(rabbitTemplate);

        verify(rabbitTemplate).setMandatory(true);
    }

    @Test
    @DisplayName("nack 回调与退回回调都会注册，且回调本身可安全执行（含 correlation 为 null）")
    void registersConfirmAndReturnsCallbacks() {
        new RabbitTemplateConfig(rabbitTemplate);

        ArgumentCaptor<RabbitTemplate.ConfirmCallback> confirm =
                ArgumentCaptor.forClass(RabbitTemplate.ConfirmCallback.class);
        ArgumentCaptor<RabbitTemplate.ReturnsCallback> returns =
                ArgumentCaptor.forClass(RabbitTemplate.ReturnsCallback.class);
        verify(rabbitTemplate).setConfirmCallback(confirm.capture());
        verify(rabbitTemplate).setReturnsCallback(returns.capture());

        assertThat(confirm.getValue()).isNotNull();
        assertThat(returns.getValue()).isNotNull();

        // 三条路径：ack（什么都不做）、nack、correlation 为 null 的 nack —— 都不能抛异常
        confirm.getValue().confirm(new CorrelationData("m-1"), true, null);
        confirm.getValue().confirm(new CorrelationData("m-2"), false, "channel error");
        confirm.getValue().confirm(null, false, "unknown");

        returns.getValue().returnedMessage(new ReturnedMessage(
                new Message(new byte[0]), 312, "NO_ROUTE", RabbitTopology.ORDER_EXCHANGE,
                RabbitTopology.ORDER_ROUTING_KEY));
    }

    @Test
    @DisplayName("nack 日志里必须能认出是哪条消息：ack 不刷 WARN，nack 带 messageId，correlation 为空打 null")
    void confirmCallbackLogsOnlyOnNackWithMessageId() {
        new RabbitTemplateConfig(rabbitTemplate);
        ArgumentCaptor<RabbitTemplate.ConfirmCallback> confirm =
                ArgumentCaptor.forClass(RabbitTemplate.ConfirmCallback.class);
        verify(rabbitTemplate).setConfirmCallback(confirm.capture());
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(RabbitTemplateConfig.class)).addAppender(appender);

        confirm.getValue().confirm(new CorrelationData("m-1"), true, null);
        assertThat(appender.list).as("确认成功不该刷 WARN").isEmpty();

        confirm.getValue().confirm(new CorrelationData("m-2"), false, "channel error");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("id=m-2") && message.contains("channel error"));

        appender.list.clear();
        confirm.getValue().confirm(null, false, "unknown");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains("id=null"));
    }

    @Test
    @DisplayName("退回日志要带 exchange / routingKey / replyCode / replyText，光写一句「退回了」等于没信息")
    void returnsCallbackLogsRoutingDetails() {
        new RabbitTemplateConfig(rabbitTemplate);
        ArgumentCaptor<RabbitTemplate.ReturnsCallback> returns =
                ArgumentCaptor.forClass(RabbitTemplate.ReturnsCallback.class);
        verify(rabbitTemplate).setReturnsCallback(returns.capture());
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(RabbitTemplateConfig.class)).addAppender(appender);

        returns.getValue().returnedMessage(new ReturnedMessage(
                new Message(new byte[0]), 312, "NO_ROUTE", RabbitTopology.ORDER_EXCHANGE,
                RabbitTopology.ORDER_ROUTING_KEY));

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.contains(RabbitTopology.ORDER_EXCHANGE)
                        && message.contains(RabbitTopology.ORDER_ROUTING_KEY)
                        && message.contains("312")
                        && message.contains("NO_ROUTE"));
    }
}