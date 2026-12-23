package org.asura.kafka.config;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 消费失败的处理策略：重试有限次，还不行就进死信 topic；死信消费者自己不许再把消息往外转。
 *
 * <p>Boot 会自动把容器上唯一的 {@link CommonErrorHandler} Bean 装到监听容器，
 * 所以这里只需要声明 Bean，不用手工构造容器工厂。</p>
 *
 * <p>不配的话用的是默认处理器：默认只打日志、跳过，消息就悄悄没了——这是很多"消息丢了"的真实原因。</p>
 *
 * <p><b>反序列化失败是另一条路径</b>：{@code JsonDeserializer} 在 {@code poll()} 阶段就抛
 * {@code RecordDeserializationException}，异常根本没进监听器，{@link DefaultErrorHandler} 也不会被调用；
 * 容器对它的处理是 seek 回原 offset 重试，于是<b>一条坏消息能把整个分区卡死</b>（同一条 offset 反复刷日志）。
 * 所以 consumer 的 value-deserializer 必须是 {@code ErrorHandlingDeserializer}（见 application.yml），
 * 它把失败包成 {@link DeserializationException} 当消息体往下传，错误处理器才接得住。</p>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class KafkaErrorHandlingConfig {

    @Bean
    public CommonErrorHandler kafkaErrorHandler(
            KafkaTemplate<Object, Object> kafkaTemplate, KafkaProperties kafkaProperties) {
        // 默认发到 "<原 topic>-dlt"，分区沿用原记录；需要改名字才用另一个构造器传 TopicPartition。
        // 按 payload 类型选模板：反序列化失败时 value 是 byte[]，走 JsonSerializer 会被 base64 编码，
        // 死信里只剩一串 base64，人工排查时看不到原文——那正是死信最该有的东西。
        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, rawDltTemplate(kafkaProperties));
        templates.put(Object.class, kafkaTemplate);
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(templates);

        // 间隔 500ms、最多重试 2 次：瞬时抖动（数据库连接池打满、下游超时）通常能缓过来
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(500L, 2L));

        // 参数非法这类异常重试一万次也是失败，直接进死信，别白白拖慢整个分区。
        // DeserializationException 同理：报文本身是坏的，重试三次只是把同一段字节再解析三次。
        handler.addNotRetryableExceptions(IllegalArgumentException.class, DeserializationException.class);

        // 进了死信就提交位移，否则重启后会反复处理同一条永远失败的消息
        handler.setCommitRecovered(true);

        handler.setRetryListeners((record, ex, deliveryAttempt) -> log.warn(
                "消费失败，第 {} 次: topic={}, partition={}, offset={}, cause={}",
                deliveryAttempt, record.topic(), record.partition(), record.offset(), ex.getMessage()));

        return handler;
    }

    /**
     * 死信消费者专用的容器工厂：value 按<b>原始字符串</b>读，不走 JSON。
     *
     * <p>死信里的 payload 可能是任何东西——包括"根本不是合法 JSON"的字节。若这里还挂
     * {@code JsonDeserializer}，同一条坏消息会在死信 topic 上再失败一次，又被
     * {@link DeadLetterPublishingRecoverer} 转投到 {@code <dlt>-dlt}，一层一层加后缀，
     * 变成死信风暴。按字符串读、解析失败只记原文，链路到此为止。</p>
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> dltContainerFactory(
            KafkaProperties kafkaProperties) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        // 主消费者的 delegate 配置会把 DLT 也带偏，这里全部清掉
        props.keySet().removeIf(key -> key.startsWith("spring.deserializer.") || key.startsWith("spring.json."));

        DefaultKafkaConsumerFactory<String, String> consumerFactory =
                new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer());

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        // 死信消费者也可能失败（比如 tracker 抛异常）：不重试、不再转投，记日志后提交位移。
        // 这里绝不能再挂 DeadLetterPublishingRecoverer，否则就是"死信的死信的死信"。
        factory.setCommonErrorHandler(dltErrorHandler());
        return factory;
    }

    /**
     * 死信转投用的"原始字节"模板：value 原样写入，不做 JSON 编码。
     *
     * <p>{@code DeadLetterPublishingRecoverer} 只在 payload 是 {@code byte[]} 时用这个模板
     * （反序列化失败的那条路径），业务异常路径仍然是正常 JSON。</p>
     */
    private static KafkaOperations<String, byte[]> rawDltTemplate(KafkaProperties kafkaProperties) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties());
        DefaultKafkaProducerFactory<String, byte[]> factory = new DefaultKafkaProducerFactory<>(
                props, new StringSerializer(), new ByteArraySerializer());
        return new KafkaTemplate<>(factory);
    }

    private static DefaultErrorHandler dltErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                (record, ex) -> log.error("死信处理失败，跳过并提交: topic={}, partition={}, offset={}",
                        record.topic(), record.partition(), record.offset(), ex),
                new FixedBackOff(0L, 0L));
        handler.setCommitRecovered(true);
        return handler;
    }
}