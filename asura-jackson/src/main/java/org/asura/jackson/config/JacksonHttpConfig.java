package org.asura.jackson.config;

import org.asura.jackson.consts.DateTimeConstants;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ext.javatime.deser.LocalDateDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalDateTimeDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalTimeSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * 让 HTTP 层（Jackson 3）的 {@code java.time} 输出与 {@link JacksonConfig} 的 Jackson 2 完全一致。
 *
 * <p>为什么需要这一层：{@code spring.jackson.date-format} 只作用于 {@link java.util.Date}，
 * 对 {@link LocalDateTime} 无效。实测同一份数据两条链路的结果是
 * {@code 2026-12-07T10:30:00}（HTTP）与 {@code 2026-12-07 10:30:00}（ObjectMapper）——
 * 一个带 T、一个带空格。更麻烦的是反方向：把 {@code /mapper/person} 的输出原样 POST 给
 * {@code /http/person} 会 400，因为 Jackson 3 只认 ISO-8601。
 *
 * <p>Boot 4 里改 HTTP 层 JSON 行为的正确入口是 {@code JsonMapperBuilderCustomizer}，
 * 而不是往容器里注册一个 Jackson 2 的 {@code ObjectMapper}——后者根本不会被 MVC 用到。
 */
@Configuration
public class JacksonHttpConfig {

    @Bean
    public JsonMapperBuilderCustomizer javaTimeFormatCustomizer() {
        DateTimeFormatter dateTimeFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT);
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_DATE_FORMAT);
        DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern(DateTimeConstants.DEFAULT_TIME_FORMAT);

        SimpleModule module = new SimpleModule("asura-java-time");
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(dateTimeFormatter));
        module.addSerializer(LocalDate.class, new LocalDateSerializer(dateFormatter));
        module.addSerializer(LocalTime.class, new LocalTimeSerializer(timeFormatter));
        module.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(dateTimeFormatter));
        module.addDeserializer(LocalDate.class, new LocalDateDeserializer(dateFormatter));
        module.addDeserializer(LocalTime.class, new LocalTimeDeserializer(timeFormatter));

        return builder -> builder.addModule(module);
    }
}
