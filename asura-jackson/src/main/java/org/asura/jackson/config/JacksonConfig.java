package org.asura.jackson.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalTimeSerializer;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import org.asura.jackson.consts.DateTimeConstants;
import org.asura.jackson.time.DateTimes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Date;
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

    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.setLocale(Locale.CHINA);

        // 时区必须显式指定：ObjectMapper 默认 UTC，而 LocalDateTime 不带时区，
        // 两者不统一时，同一份报文里的 Date 与 LocalDateTime 会差 8 小时
        TimeZone timeZone = TimeZone.getTimeZone(ZoneId.of(DateTimeConstants.DEFAULT_TIME_ZONE));
        objectMapper.setTimeZone(timeZone);

        SimpleDateFormat dateFormat = new SimpleDateFormat(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT);
        dateFormat.setTimeZone(timeZone);
        // SimpleDateFormat 默认 lenient，会把 2026-02-31 滚成 3 月 3 日；Date 本身已改走严格解析，
        // 这一行兜住 Calendar 等仍由 dateFormat 处理的类型
        dateFormat.setLenient(false);
        objectMapper.setDateFormat(dateFormat);

        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        objectMapper.disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE);
        // 上游多传字段不应该让整条请求失败；确实需要严格校验的接口，用 @JsonIgnoreProperties(ignoreUnknown = false) 单独收紧
        objectMapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

        JavaTimeModule javaTimeModule = new JavaTimeModule();
        // 三个 formatter 都来自 DateTimeConstants.strict：STRICT + uuuu。
        // 用默认的 ofPattern 会走 SMART 解析，2026-02-31 会被静默夹成 2026-02-28
        javaTimeModule.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT)));
        javaTimeModule.addSerializer(LocalDate.class, new LocalDateSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_FORMAT)));
        javaTimeModule.addSerializer(LocalTime.class, new LocalTimeSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_TIME_FORMAT)));

        javaTimeModule.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT)));
        javaTimeModule.addDeserializer(LocalDate.class, new LocalDateDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_FORMAT)));
        javaTimeModule.addDeserializer(LocalTime.class, new LocalTimeDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_TIME_FORMAT)));

        objectMapper.registerModule(javaTimeModule);

        // Date 单独接管：SimpleDateFormat 的 format/parse 既不严格又非线程安全，
        // 换成 DateTimeFormatter（不可变）+ DateTimes 里统一的严格口径
        SimpleModule dateModule = new SimpleModule("asura-strict-date");
        dateModule.addSerializer(Date.class, new StrictDateSerializer());
        dateModule.addDeserializer(Date.class, new StrictDateDeserializer());
        objectMapper.registerModule(dateModule);

        // 让不带 @JsonProperty 的构造器参数也能按名字绑定，record 与全参构造依赖它
        objectMapper.registerModule(new ParameterNamesModule());

        return objectMapper;
    }

    /** {@code Date} → {@code 2026-12-07 10:30:00}（北京时间），不再输出毫秒数 */
    private static final class StrictDateSerializer extends StdSerializer<Date> {

        StrictDateSerializer() {
            super(Date.class);
        }

        @Override
        public void serialize(Date value, JsonGenerator generator, SerializerProvider provider) throws IOException {
            generator.writeString(DateTimes.format(value));
        }
    }

    /**
     * 只认 {@code yyyy-MM-dd HH:mm:ss}（严格）与毫秒时间戳；空字符串按未填处理。
     *
     * <p>不改 lenient 的话，{@code 2026-02-31 10:30:00} 会变成 3 月 3 日、{@code 25:61:61} 会滚到次日，
     * 而且 LocalDateTime 与 Date 对同一份非法输入给出**不同**日期（2 月 28 日 vs 3 月 3 日）。
     */
    private static final class StrictDateDeserializer extends StdDeserializer<Date> {

        StrictDateDeserializer() {
            super(Date.class);
        }

        @Override
        public Date deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return new Date(parser.getLongValue());
            }
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                String text = parser.getText().trim();
                if (text.isEmpty()) {
                    return null;
                }
                try {
                    return DateTimes.parse(text);
                } catch (DateTimeParseException e) {
                    // 不用 weirdStringException：它会在前面拼 "Cannot deserialize value of type `java.util.Date`"，
                    // 对排查没用，还把 Java 类型名端给调用方
                    throw MismatchedInputException.from(parser, Date.class, e.getMessage());
                }
            }
            // 走到这里说明是布尔/对象/数组之类的值。这里不转调 handleUnexpectedToken：
            // 它必抛，抛出来的句子是 "Cannot deserialize value of type `java.util.Date` from Boolean value"，
            // 既带 Java 类型名又是英文；自己抛一句同一口径的中文，顺带把这条分支变成可覆盖的普通分支。
            throw MismatchedInputException.from(parser, Date.class,
                    "date 只接受 \"" + DateTimeConstants.DEFAULT_DATE_TIME_FORMAT
                            + "\" 格式的字符串或毫秒时间戳，收到的是非字符串、非数字的值（布尔/对象/数组/null）");
        }
    }
}