package org.asura.rabbitmq.config;

import org.springframework.amqp.support.converter.DefaultJacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 消息序列化方式：统一用 JSON。
 *
 * <p>默认的 {@code SimpleMessageConverter} 要求对象实现 {@link java.io.Serializable}，走 JDK 序列化：
 * 体积大、跨语言不可读、反序列化还有安全风险。</p>
 *
 * <p>这个 Bean 必须放在独立配置类里，不能和挂回调的配置写在同一个类上：自动配置创建
 * {@code RabbitTemplate} 时要先拿到 {@link MessageConverter}，如果转换器和"注入 RabbitTemplate"
 * 落在同一个配置类，就会形成构造器循环依赖，启动直接失败。</p>
 */
@Configuration(proxyBeanMethods = false)
public class RabbitConverterConfig {

    @Bean
    public MessageConverter jsonMessageConverter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        // 消息头里的 __TypeId__ 指定了反序列化目标类型（死信重投、发送方写入具体类型时都有），
        // 转换器默认只信任 java.util / java.lang，读自己的实体类会直接抛
        // "The class ... is not in the trusted packages"，消息当场处理失败。
        // 注意：Jackson 3 版映射器的信任项是"包名精确 equals"，不支持 com.foo.* 这类通配符，
        // 写了通配符等于没写，必须把实体所在包原样列出来。
        DefaultJacksonJavaTypeMapper typeMapper = new DefaultJacksonJavaTypeMapper();
        typeMapper.addTrustedPackages("org.asura.rabbitmq.domain");
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }
}
