package org.asura.restful.controller;

import org.asura.common.util.UlidGenerator;
import org.asura.common.util.UuidV7Utils;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link IdExampleController} 的纯单元测试：三个接口的返回结构。 */
class IdExampleControllerTest {

    private final IdExampleController controller = new IdExampleController();

    @Test
    void helloReturnsFormattedTimestamp() {
        String body = controller.hello();
        // 能被同一 formatter 解析回来就说明格式没跑偏
        assertDoesNotThrowParse(body);
    }

    @Test
    void uuid7EndpointReturnsParsableId() {
        Map<String, Object> body = controller.uuidV7();

        String id = (String) body.get("id");
        assertTrue(UuidV7Utils.isValidV7String(id));
        assertEquals(7, body.get("version"), "接口返回的 version 字段应是 7");
        assertNotNull(body.get("generatedAt"));
        // generatedAt 必须能从 id 里反解出来，证明两者一致而不是各算各的
        assertEquals(UuidV7Utils.parseInstant(UUID.fromString(id)).toString(), body.get("generatedAt"));
    }

    @Test
    void ulidEndpointReturnsParsableId() {
        Map<String, Object> body = controller.ulid();

        String id = (String) body.get("id");
        assertTrue(UlidGenerator.isValid(id));
        assertNotNull(body.get("generatedAt"));
    }

    private void assertDoesNotThrowParse(String body) {
        LocalDateTime.parse(body, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
