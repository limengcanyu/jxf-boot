package org.asura.jackson.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalTimeSerializer;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import org.asura.jackson.consts.DateTimeConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Jackson 2 的 ObjectMapper 配置，用于消息体、缓存值、调用第三方 SDK 等**非 HTTP** 场景。
 *
 * 注意 Spring Boot 4 的两套栈：
 * 1. HTTP 层（@RestController 的出入参）由 Boot 自动配置的 Jackson 3（tools.jackson）处理，
 *    通过 spring.jackson.* 配置，本类中的 ObjectMapper 不参与；
 * 2. 本 Bean 供应用代码显式注入使用，例如 MQ 序列化、Redis 缓存、签名校验。
 *    如果期望 HTTP 也使用这套规则，需要改成自定义 JsonMapperBuilderCustomizer，而不是往容器里丢一个 Jackson 2 的 ObjectMapper。
 */
@Configuration
public class JacksonConfig {

    private static final String TIME_ZONE = "Asia/Shanghai";

    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.setLocale(Locale.CHINA);

        // 时区必须显式指定：ObjectMapper 默认 UTC，而 LocalDateTime 不带时区，
        // 两者不统一时，同一份报文里的 Date 与 LocalDateTime 会差 8 小时
        TimeZone timeZone = TimeZone.getTimeZone(ZoneId.of(TIME_ZONE));
        objectMapper.setTimeZone(timeZone);

        SimpleDateFormat dateFormat = new SimpleDateFormat(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT);
        dateFormat.setTimeZone(timeZone);
        objectMapper.setDateFormat(dateFormat);

        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        objectMapper.disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE);
        // 上游多传字段不应该让整条请求失败；确实需要严格校验的接口，用 @JsonIgnoreProperties(ignoreUnknown = false) 单独收紧
        objectMapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

        JavaTimeModule javaTimeModule = new JavaTimeModule();
        DateTimeFormatter dateTimeFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT);
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_DATE_FORMAT);
        DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_TIME_FORMAT);

        javaTimeModule.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(dateTimeFormatter));
        javaTimeModule.addSerializer(LocalDate.class, new LocalDateSerializer(dateFormatter));
        javaTimeModule.addSerializer(LocalTime.class, new LocalTimeSerializer(timeFormatter));

        javaTimeModule.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(dateTimeFormatter));
        javaTimeModule.addDeserializer(LocalDate.class, new LocalDateDeserializer(dateFormatter));
        javaTimeModule.addDeserializer(LocalTime.class, new LocalTimeDeserializer(timeFormatter));

        objectMapper.registerModule(javaTimeModule);
        // 让不带 @JsonProperty 的构造器参数也能按名字绑定，record 与全参构造依赖它
        objectMapper.registerModule(new ParameterNamesModule());

        return objectMapper;
    }
}
