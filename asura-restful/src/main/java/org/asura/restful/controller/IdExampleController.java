package org.asura.restful.controller;

import org.asura.common.util.UlidGenerator;
import org.asura.common.util.UuidV7Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 示例接口：时间戳 + 两种有序 ID。
 *
 * <p>原类里有一个没用到的 {@code @Autowired}，注释里的地址还是旧端口 8091。
 */
@RestController
@RequestMapping("/example")
public class IdExampleController {

    private static final Logger log = LoggerFactory.getLogger(IdExampleController.class);

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 当前时间，用来验证服务是否活着，并能看到 traceId 是否进了日志。 */
    @GetMapping("/hello")
    public String hello() {
        log.info("call hello......");
        return LocalDateTime.now().format(FORMATTER);
    }

    /** 生成一个 UUID v7，同时返回从中解析出的时间，证明它自带时间戳且可排序。 */
    @GetMapping("/id/uuid7")
    public Map<String, Object> uuidV7() {
        String id = UuidV7Utils.generateString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("version", UuidV7Utils.generate().version());
        body.put("generatedAt", UuidV7Utils.parseInstant(java.util.UUID.fromString(id)).toString());
        return body;
    }

    /** 生成一个 ULID，同样能反解时间。 */
    @GetMapping("/id/ulid")
    public Map<String, Object> ulid() {
        String id = UlidGenerator.generate();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", id);
        body.put("generatedAt", UlidGenerator.parseInstant(id).toString());
        return body;
    }
}
