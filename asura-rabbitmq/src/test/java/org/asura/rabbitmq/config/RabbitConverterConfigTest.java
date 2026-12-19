package org.asura.rabbitmq.config;

import org.asura.rabbitmq.domain.OrderMessage;
import org.asura.rabbitmq.domain.StockResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.DefaultJacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 消息体是 JSON 而不是 JDK 序列化，且本模块实体必须在"可信包"里——
 * 少了这一条，带 {@code __TypeId__} 的消息一读就抛 "not in the trusted packages"，
 * 表现是"消息明明到了、消费端一直失败"。
 */
class RabbitConverterConfigTest {

    private final MessageConverter converter = new RabbitConverterConfig().jsonMessageConverter();

    @Test
    @DisplayName("使用 Jackson JSON 转换器，而不是要求 Serializable 的默认实现")
    void usesJacksonJsonConverter() {
        assertThat(converter).isInstanceOf(JacksonJsonMessageConverter.class);
    }

    @Test
    @DisplayName("实体包已加入可信列表，消息能原样往返")
    void domainPackageIsTrusted() {
        DefaultJacksonJavaTypeMapper mapper = (DefaultJacksonJavaTypeMapper)
                ((JacksonJsonMessageConverter) converter).getJavaTypeMapper();
        @SuppressWarnings("unchecked")
        Set<String> trusted = (Set<String>) ReflectionTestUtils.getField(mapper, "trustedPackages");

        assertThat(trusted).contains("org.asura.rabbitmq.domain");

        OrderMessage order = new OrderMessage("o-1", "机械键盘", 2, new BigDecimal("399.00"));
        Object roundTrip = converter.fromMessage(converter.toMessage(order, new MessageProperties()));
        assertThat(roundTrip).isEqualTo(order);

        StockResult result = new StockResult("o-1", false, "库存不足");
        Object resultRoundTrip = converter.fromMessage(converter.toMessage(result, new MessageProperties()));
        assertThat(resultRoundTrip).isEqualTo(result);
    }

    @Test
    @DisplayName("消息头里有 __TypeId__，跨语言/跨版本消费端靠它决定反序列化目标")
    void writesTypeIdHeader() {
        Message message = converter.toMessage(new StockResult("o-1", true, "ok"), new MessageProperties());

        assertThat(message.getMessageProperties().getHeaders())
                .containsEntry("__TypeId__", StockResult.class.getName());
    }
}