package org.asura.jackson.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.asura.jackson.dto.ApiResult;
import org.asura.jackson.dto.Notification;
import org.asura.jackson.dto.Person;
import org.asura.jackson.dto.SampleData;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 同一份数据走两条序列化链路的对照。
 *
 * <p>{@code /http/*} 的返回值交给 Spring MVC 处理，由 Boot 4 自动配置的 Jackson 3 序列化，
 * 规则来自 {@code spring.jackson.*}；{@code /mapper/*} 用注入的 Jackson 2 {@code ObjectMapper}
 * 先手工序列化成字符串，再以 {@code text/plain} 原样输出。
 *
 * <p>两个接口返回的数据完全一样，输出却可能不同——这正是"Boot 4 有两套 JSON 栈"的实际影响。
 */
@RestController
@RequestMapping("/api/jackson")
public class JacksonDemoController {

    private final ObjectMapper objectMapper;

    public JacksonDemoController(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** HTTP 层（Jackson 3）序列化 {@link Person} */
    @GetMapping("/http/person")
    public Person httpPerson() {
        return SampleData.person();
    }

    /**
     * 用注入的 ObjectMapper（Jackson 2）序列化同一份 {@link Person}，纯文本返回。
     *
     * <p>必须返回 {@code String} + {@code text/plain}：如果返回对象，Spring 还会再用 Jackson 3
     * 包一层，那就看不出 Jackson 2 的实际输出了。
     */
    @GetMapping(value = "/mapper/person", produces = MediaType.TEXT_PLAIN_VALUE)
    public String mapperPerson() throws Exception {
        return objectMapper.writeValueAsString(SampleData.person());
    }

    /** HTTP 层序列化多态集合，观察 type 字段是否输出 */
    @GetMapping("/http/notifications")
    public List<Notification> httpNotifications() {
        return SampleData.notifications();
    }

    /** HTTP 层序列化泛型返回体，观察 data 是否保持对象 */
    @GetMapping("/http/api-result")
    public ApiResult<Person> httpApiResult() {
        return ApiResult.ok(SampleData.person());
    }

    /**
     * HTTP 层反序列化：提交一份 Person 报文，原样回显解析结果。
     *
     * <p>用它验证 {@code spring.jackson.date-format} 对 {@code java.util.Date} 的作用、
     * 对未知字段的容忍度，以及 {@code LocalDateTime} 期望的输入格式。
     */
    @PostMapping("/http/person")
    public Person echoPerson(@RequestBody Person person) {
        return person;
    }
}
