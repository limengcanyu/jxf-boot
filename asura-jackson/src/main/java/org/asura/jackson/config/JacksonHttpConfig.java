package org.asura.jackson.config;

import org.asura.jackson.consts.DateTimeConstants;
import org.asura.jackson.time.DateTimes;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.ext.javatime.deser.LocalDateDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalDateTimeDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalTimeSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Date;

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
        SimpleModule module = new SimpleModule("asura-java-time");
        // 与 Jackson 2 侧同一批 formatter：STRICT + uuuu，2026-02-31 直接拒绝而不是夹成 2 月 28 日
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT)));
        module.addSerializer(LocalDate.class, new LocalDateSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_FORMAT)));
        module.addSerializer(LocalTime.class, new LocalTimeSerializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_TIME_FORMAT)));
        module.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_TIME_FORMAT)));
        module.addDeserializer(LocalDate.class, new LocalDateDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_DATE_FORMAT)));
        module.addDeserializer(LocalTime.class, new LocalTimeDeserializer(
                DateTimeConstants.strict(DateTimeConstants.DEFAULT_TIME_FORMAT)));

        // Date 也接管：spring.jackson.date-format 背后是 lenient 的 SimpleDateFormat，
        // 2026-02-31 会被滚成 3 月 3 日，且与 LocalDateTime 的结果不一致
        module.addSerializer(Date.class, new StrictDateSerializer());
        module.addDeserializer(Date.class, new StrictDateDeserializer());

        return builder -> builder.addModule(module);
    }

    /** {@code Date} → {@code 2026-12-07 10:30:00}（北京时间） */
    private static final class StrictDateSerializer extends StdSerializer<Date> {

        StrictDateSerializer() {
            super(Date.class);
        }

        @Override
        public void serialize(Date value, JsonGenerator generator, SerializationContext context) throws JacksonException {
            generator.writeString(DateTimes.format(value));
        }
    }

    /** 与 Jackson 2 侧同口径：严格解析 + 接受毫秒时间戳 + 空字符串按未填处理 */
    private static final class StrictDateDeserializer extends StdDeserializer<Date> {

        StrictDateDeserializer() {
            super(Date.class);
        }

        @Override
        public Date deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
            if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return new Date(parser.getLongValue());
            }
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                String text = parser.getString().trim();
                if (text.isEmpty()) {
                    return null;
                }
                try {
                    return DateTimes.parse(text);
                } catch (DateTimeParseException e) {
                    // 与 Jackson 2 侧同口径：只回 DateTimeParseException 的原话，不拼 Java 类型名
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