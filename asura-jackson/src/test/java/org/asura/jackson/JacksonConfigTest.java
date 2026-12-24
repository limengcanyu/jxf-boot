package org.asura.jackson;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import org.asura.jackson.config.JacksonConfig;
import org.asura.jackson.dto.ApiResult;
import org.asura.jackson.dto.EmailNotification;
import org.asura.jackson.dto.Notification;
import org.asura.jackson.dto.Person;
import org.asura.jackson.dto.SmsNotification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Jackson 2 配置的行为验证：日期格式、时区、未知字段、多态、泛型。
 */
class JacksonConfigTest {

    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new JacksonConfig().objectMapper();
    }

    @Test
    @DisplayName("dateFormat 是非 lenient 的：Calendar 类解析 2 月 31 日也直接报错，不滚到 3 月")
    void dateFormatIsNotLenient() {
        DateFormat dateFormat = mapper.getDateFormat();

        assertThat(dateFormat.isLenient())
                .as("SimpleDateFormat 默认 lenient=true，会把 2026-02-31 滚成 3 月 3 日")
                .isFalse();
    }

    @Test
    @DisplayName("Date 与 LocalDateTime 使用同一时区与同一格式，不出现 8 小时偏差")
    void serializesDateWithConfiguredTimeZone() throws Exception {
        Person person = new Person();
        person.setName("rock");
        person.setDate(Date.from(Instant.parse("2026-12-07T02:30:00Z")));
        person.setLocalDateTime(LocalDateTime.of(2026, 12, 7, 10, 30, 0));
        person.setLocalDate(LocalDate.of(2026, 12, 7));
        person.setLocalTime(LocalTime.of(10, 30, 0));

        String json = mapper.writeValueAsString(person);

        assertThat(json)
                .contains("\"date\":\"2026-12-07 10:30:00\"")
                .contains("\"localDateTime\":\"2026-12-07 10:30:00\"")
                .contains("\"localDate\":\"2026-12-07\"")
                .contains("\"localTime\":\"10:30:00\"");
    }

    @Test
    @DisplayName("序列化后的报文能原样反序列化回来")
    void roundTripsPerson() throws Exception {
        Person person = new Person("rock", Date.from(Instant.parse("2026-12-07T02:30:00Z")),
                LocalDateTime.of(2026, 12, 7, 10, 30), LocalDate.of(2026, 12, 7), LocalTime.of(10, 30));

        Person parsed = mapper.readValue(mapper.writeValueAsString(person), Person.class);

        assertThat(parsed).isEqualTo(person);
    }

    @Test
    @DisplayName("未知字段被忽略，不会让反序列化失败")
    void ignoresUnknownProperties() throws Exception {
        Person parsed = mapper.readValue(
                "{\"name\":\"rock\",\"from\":\"upstream-v2\"}", Person.class);

        assertThat(parsed.getName()).isEqualTo("rock");
    }

    @Test
    @DisplayName("多态接口按 type 字段还原成具体类型")
    void handlesPolymorphicTypes() throws Exception {
        List<Notification> notifications = List.of(
                new EmailNotification("订单已发货", "a@b.com", "发货通知"),
                new SmsNotification("验证码", "13800000000", 2));

        // 注意：直接 writeValueAsString(list) 会按运行时类型序列化，type 字段会丢；
        // 必须用 writerFor 固定声明类型，多态注解才生效
        String json = mapper.writerFor(new TypeReference<List<Notification>>() {
        }).writeValueAsString(notifications);
        assertThat(json).contains("\"type\":\"email\"").contains("\"type\":\"sms\"");

        List<Notification> parsed = mapper.readValue(json, new TypeReference<List<Notification>>() {
        });
        assertThat(parsed).hasSize(2);
        assertThat(parsed.get(0)).isInstanceOf(EmailNotification.class);
        assertThat(parsed.get(1)).isInstanceOf(SmsNotification.class);
        assertThat(parsed.get(1)).isEqualTo(new SmsNotification("验证码", "13800000000", 2));
    }

    @Test
    @DisplayName("泛型返回体必须用 TypeReference，才能还原 data 的真实类型")
    void deserializesGenericPayload() throws Exception {
        ApiResult<Person> result = ApiResult.ok(new Person("rock", null, null, null, null));

        String json = mapper.writeValueAsString(result);
        ApiResult<Person> parsed = mapper.readValue(json, new TypeReference<ApiResult<Person>>() {
        });

        assertThat(parsed.code()).isEqualTo(200);
        assertThat(parsed.data()).isInstanceOf(Person.class);
        assertThat(parsed.data().getName()).isEqualTo("rock");
    }

    @Test
    @DisplayName("误用 ApiResult.class 反序列化：data 退化成 LinkedHashMap，泛型信息丢光")
    void rawClassLosesGenericType() throws Exception {
        // 这条断言的意义在于"钉住错误做法"：改成 TypeReference 之后，data 才是 Person
        Object raw = mapper.readValue(
                "{\"code\":200,\"message\":\"OK\",\"data\":{\"name\":\"rock\"}}", ApiResult.class);

        assertThat(((ApiResult<?>) raw).data()).isInstanceOf(LinkedHashMap.class);
    }

    @Test
    @DisplayName("直接序列化集合会丢多态 type 字段，必须 writerFor 固定声明类型")
    void plainWriteDropsTypeField() throws Exception {
        List<Notification> notifications = List.of(new SmsNotification("验证码", "13800000000", 2));

        // 按运行时类型序列化：SmsNotification 上没有 @JsonTypeInfo，type 不会输出
        String wrong = mapper.writeValueAsString(notifications);
        assertThat(wrong).doesNotContain("\"type\"");

        String right = mapper.writerFor(new TypeReference<List<Notification>>() {
        }).writeValueAsString(notifications);
        assertThat(right).contains("\"type\":\"sms\"");
    }

    @Test
    @DisplayName("未知字段默认忽略，但可以按需对某个 mapper 收紧")
    void unknownPropertiesCanBeTightenedPerMapper() throws Exception {
        ObjectMapper strict = mapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

        assertThatThrownBy(() -> strict.readValue("{\"name\":\"rock\",\"from\":\"v2\"}", Person.class))
                .isInstanceOf(UnrecognizedPropertyException.class);
    }

    @Test
    @DisplayName("Date 只接受配置的格式，标准 ISO-8601 反而解析不了")
    void dateAcceptsOnlyConfiguredFormat() throws Exception {
        Person parsed = mapper.readValue("{\"date\":\"2026-12-07 10:30:00\"}", Person.class);
        assertThat(parsed.getDate()).isNotNull();

        // 只认配置格式，标准 ISO 输入会被拒——这是"格式化输出"换来的代价
        assertThatThrownBy(() -> mapper.readValue("{\"date\":\"2026-12-07T02:30:00Z\"}", Person.class))
                .hasMessageContaining("could not be parsed");
    }

    @Test
    @DisplayName("关闭 WRITE_DATES_AS_TIMESTAMPS 后 Date 输出字符串而不是毫秒数")
    void dateIsWrittenAsString() throws Exception {
        Person person = new Person();
        person.setDate(Date.from(Instant.parse("2026-12-07T02:30:00Z")));

        String json = mapper.writeValueAsString(person);

        assertThat(json).contains("\"date\":\"2026-12-07 10:30:00\"");
        assertThat(json).doesNotContain("\"date\":1765");
    }

    @Test
    @DisplayName("不存在的日期直接拒绝：不再把 2 月 31 日静默夹成 2 月 28 日")
    void rejectsImpossibleLocalDate() {
        assertThatThrownBy(() -> mapper.readValue("{\"localDate\":\"2026-02-31\"}", Person.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Invalid date 'FEBRUARY 31'");
    }

    @Test
    @DisplayName("不存在的日期时间同样拒绝，不会落到前后某一天")
    void rejectsImpossibleLocalDateTime() {
        assertThatThrownBy(() -> mapper.readValue("{\"localDateTime\":\"2026-02-31 10:30:00\"}", Person.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Invalid date 'FEBRUARY 31'");
    }

    @Test
    @DisplayName("Date 与 LocalDateTime 同口径：2 月 31 日两边都拒绝，不再一个 2-28 一个 3-03")
    void dateRejectsImpossibleDay() {
        // 改之前：LocalDateTime 得 2026-02-28，Date 滚成 2026-03-03，同一份报文两个日期
        assertThatThrownBy(() -> mapper.readValue("{\"date\":\"2026-02-31 10:30:00\"}", Person.class))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Invalid date 'FEBRUARY 31'");
    }

    @Test
    @DisplayName("越界的时分秒不再滚到次日")
    void dateRejectsImpossibleTime() {
        assertThatThrownBy(() -> mapper.readValue("{\"date\":\"2026-12-07 25:61:61\"}", Person.class))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Invalid value for MinuteOfHour");
    }

    @Test
    @DisplayName("24:00:00 被拒：契约是 00:00-23:59，不是「当天结束」")
    void timeRejectsEndOfDayMarker() {
        assertThatThrownBy(() -> mapper.readValue("{\"localTime\":\"24:00:00\"}", Person.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Invalid value for HourOfDay");
    }

    @Test
    @DisplayName("Date 仍接受毫秒时间戳，严格化没有砍掉这个能力")
    void dateAcceptsEpochMillis() throws Exception {
        long millis = Date.from(Instant.parse("2026-12-07T02:30:00Z")).getTime();

        Person parsed = mapper.readValue("{\"date\":" + millis + "}", Person.class);

        assertThat(parsed.getDate()).isEqualTo(new Date(millis));
        assertThat(mapper.writeValueAsString(parsed)).contains("\"date\":\"2026-12-07 10:30:00\"");
    }

    @Test
    @DisplayName("对象、布尔等非文本非数字的值给标准 400，而不是 500")
    void dateRejectsOtherJsonTypes() {
        assertThatThrownBy(() -> mapper.readValue("{\"date\":{}}", Person.class))
                .isInstanceOf(MismatchedInputException.class);
        assertThatThrownBy(() -> mapper.readValue("{\"date\":true}", Person.class))
                .isInstanceOf(MismatchedInputException.class);
    }

    @Test
    @DisplayName("数组也不是合法的 Date 值：同样走标准 MismatchedInputException")
    void dateRejectsArrayValue() {
        assertThatThrownBy(() -> mapper.readValue("{\"date\":[]}", Person.class))
                .isInstanceOf(MismatchedInputException.class);
    }

    @Test
    @DisplayName("空字符串一律按「没填」处理，不当成 1970 年")
    void emptyStringMeansUnset() throws Exception {
        Person parsed = mapper.readValue(
                "{\"date\":\"\",\"localDateTime\":\"\",\"localDate\":\"\",\"localTime\":\"\"}", Person.class);

        assertThat(parsed.getDate()).isNull();
        assertThat(parsed.getLocalDateTime()).isNull();
        assertThat(parsed.getLocalDate()).isNull();
        assertThat(parsed.getLocalTime()).isNull();
    }
}
