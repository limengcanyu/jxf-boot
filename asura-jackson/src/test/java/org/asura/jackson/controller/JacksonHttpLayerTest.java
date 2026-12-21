package org.asura.jackson.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层（Jackson 3）与注入的 ObjectMapper（Jackson 2）的一致性。
 *
 * <p>这是本模块最核心的断言：同一份数据走两条链路，输出必须逐字符相同。
 * 不管这边，两条链路会分别给出 {@code 2026-12-07 10:30:00} 和 {@code 2026-12-07T10:30:00}，
 * 而且 {@code /mapper/person} 的输出原样 POST 回 {@code /http/person} 会 400。
 */
@SpringBootTest
@AutoConfigureMockMvc
class JacksonHttpLayerTest {

    @Autowired
    private MockMvc mockMvc;

    private String httpPerson() throws Exception {
        return mockMvc.perform(get("/api/jackson/http/person"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String mapperPerson() throws Exception {
        return mockMvc.perform(get("/api/jackson/mapper/person"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("两条链路的 Person 输出逐字符相同")
    void httpAndObjectMapperAgreeOnPerson() throws Exception {
        String viaHttp = httpPerson();
        String viaMapper = mapperPerson();

        assertThat(viaHttp).isEqualTo(viaMapper);
        assertThat(viaHttp).contains("\"localDateTime\":\"2026-12-07 10:30:00\"");
    }

    @Test
    @DisplayName("ObjectMapper 的输出可以原样回灌给 HTTP 层")
    void mapperOutputIsAcceptedByHttpLayer() throws Exception {
        String json = mapperPerson();

        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.localDateTime").value("2026-12-07 10:30:00"));
    }

    @Test
    @DisplayName("HTTP 层按 type 字段输出多态集合")
    void notificationsKeepTypeField() throws Exception {
        mockMvc.perform(get("/api/jackson/http/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("email"))
                .andExpect(jsonPath("$[1].type").value("sms"))
                .andExpect(jsonPath("$[1].retryTimes").value(2));
    }

    @Test
    @DisplayName("HTTP 层序列化泛型返回体，data 保持对象")
    void apiResultKeepsDataAsObject() throws Exception {
        mockMvc.perform(get("/api/jackson/http/api-result"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.name").value("rock"))
                .andExpect(jsonPath("$.data.localDate").value("2026-12-07"));
    }

    @Test
    @DisplayName("未知字段被忽略，不中断反序列化")
    void unknownFieldsAreIgnored() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"name\":\"rock\",\"from\":\"upstream-v2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("rock"));
    }

    @Test
    @DisplayName("空请求体返回 400，消息里不带 controller 方法签名")
    void emptyBodyGivesReadableError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("请求体不能为空");
        assertThat(body).doesNotContain("org.asura").doesNotContain("echoPerson");
    }

    @Test
    @DisplayName("坏 JSON 返回 400，消息里不带包名与字节偏移")
    void malformedJsonGivesReadableError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{oops"))
                .andExpect(status().isBadRequest())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("Unexpected character");
        assertThat(body).doesNotContain("org.asura")
                .doesNotContain("byte offset")
                .doesNotContain("StreamReadFeature");
    }

    @Test
    @DisplayName("Date 只认配置的格式：标准 ISO-8601 输入返回 400")
    void dateRejectsIsoInput() throws Exception {
        // 这是 spring.jackson.date-format 的代价，写进断言语义才不会被误当 bug 改掉
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":\"2026-12-07T02:30:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("could not be parsed")));
    }

    @Test
    @DisplayName("LocalTime 少写秒数会被拒：格式是固定的 HH:mm:ss")
    void localTimeRequiresSeconds() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"localTime\":\"10:30\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("could not be parsed at index 5")));
    }

    @Test
    @DisplayName("未知路径 404，形状与 400 一致：error 是 not-found，不是 Spring 默认的英文 Not Found")
    void unknownPath() throws Exception {
        mockMvc.perform(get("/api/jackson/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not-found"))
                .andExpect(jsonPath("$.message").value("资源不存在：/api/jackson/nope"))
                // 框架默认响应才有的字段；它出现就说明 advice 没接住
                .andExpect(jsonPath("$.timestamp").doesNotExist())
                .andExpect(jsonPath("$.path").doesNotExist());
    }

    @Test
    @DisplayName("方法不对 405，说清支持哪些方法（默认响应只有英文 Method Not Allowed）")
    void wrongMethod() throws Exception {
        mockMvc.perform(delete("/api/jackson/http/person"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("method-not-allowed"))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("DELETE"),
                                org.hamcrest.Matchers.containsString("GET"),
                                org.hamcrest.Matchers.containsString("POST"))))
                .andExpect(jsonPath("$.timestamp").doesNotExist());
    }

    @Test
    @DisplayName("Content-Type 不对 415，说清收到什么、接受什么")
    void wrongContentType() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("text/plain")
                        .content("name=x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("unsupported-media-type"))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("text/plain"),
                                org.hamcrest.Matchers.containsString("application/json"))))
                .andExpect(jsonPath("$.timestamp").doesNotExist());
    }

    @Test
    @DisplayName("Accept 满足不了 406，且 body 不为空（默认行为是空响应，调用方看不出原因）")
    void notAcceptableStillExplains() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/jackson/mapper/person")
                        .accept("application/json"))
                .andExpect(status().isNotAcceptable())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("not-acceptable").contains("text/plain");
    }

    @Test
    @DisplayName("空字符串的 Date 按「没填」处理：200 且 date 为 null，不当成 1970 年")
    void emptyDateMeansUnsetOverHttp() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").doesNotExist());
    }

    @Test
    @DisplayName("布尔/对象这类非文本非数字的 Date 值给 400，不是 500")
    void dateRejectsOtherJsonTypesOverHttp() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                // 不带 "Cannot deserialize value of type `java.util.Date`"，也不带 JsonToken 枚举名
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("非字符串、非数字")));

        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"));
    }

    @Test
    @DisplayName("不合格式的 Date 被拒时，消息里只有解析器原话，不带 java.util.Date 类型名")
    void unparsableDateExplainsWithoutTypeName() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":\"昨天\"}"))
                .andExpect(status().isBadRequest())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("bad-request").doesNotContain("java.util.Date");
    }

    @Test
    @DisplayName("2 月 31 日在两条链路上都被拒：HTTP 400，消息里不带 Java 类型名")
    void impossibleDateRejectedOverHttp() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"localDate\":\"2026-02-31\"}"))
                .andExpect(status().isBadRequest())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("Invalid date 'FEBRUARY 31'");
        assertThat(body).doesNotContain("org.asura").doesNotContain("java.time");
    }

    @Test
    @DisplayName("java.util.Date 不再 lenient：2 月 31 日不滚成 3 月 3 日")
    void dateNoLongerRollsOver() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":\"2026-02-31 10:30:00\"}"))
                .andExpect(status().isBadRequest())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("Invalid date 'FEBRUARY 31'");
        assertThat(body).doesNotContain("2026-03-03").doesNotContain("java.util.Date");
    }

    @Test
    @DisplayName("Date 仍接受毫秒时间戳，按北京时间还原")
    void dateAcceptsEpochMillis() throws Exception {
        long millis = java.util.Date.from(java.time.Instant.parse("2026-12-07T02:30:00Z")).getTime();

        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":" + millis + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-12-07 10:30:00"));
    }

    @Test
    @DisplayName("LocalTime 的 24:00:00 被拒，不静默变 00:00")
    void endOfDayMarkerRejected() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"localTime\":\"24:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("Invalid value for HourOfDay")));
    }

    @Test
    @DisplayName("把对象/布尔填给 Date 是 400，不是 500")
    void dateRejectsNonScalarOverHttp() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":{}}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("空字符串按「没填」处理，不当成 1970 年")
    void emptyStringMeansUnset() throws Exception {
        mockMvc.perform(post("/api/jackson/http/person")
                        .contentType("application/json")
                        .content("{\"date\":\"\",\"localDateTime\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").doesNotExist())
                .andExpect(jsonPath("$.localDateTime").doesNotExist());
    }
}
