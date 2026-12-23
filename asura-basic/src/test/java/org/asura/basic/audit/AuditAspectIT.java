package org.asura.basic.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审计切面必须真的打日志——整改前它是 debug 级别，而 root 是 INFO，
 * 整个演示跑下来一行都看不到。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("审计切面：类型、耗时、慢调用告警")
class AuditAspectIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @SuppressWarnings("rawtypes")
    private Map get(String uri) {
        return client.get().uri(uri).exchange()
                .expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    @Test
    @DisplayName("新增走完之后，日志里有类型名与耗时")
    void addIsAudited(CapturedOutput output) {
        Map body = get("/audit/add");

        assertThat(body.get("data")).isEqualTo("success");
        assertThat(output).contains("操作审计 方法：addRecord 类型：新增 正常结束");
    }

    @Test
    @DisplayName("更新走的是另一个类型名")
    void updateIsAudited(CapturedOutput output) {
        get("/audit/update");

        assertThat(output).contains("操作审计 方法：updateRecord 类型：更新 正常结束");
    }

    @Test
    @DisplayName("慢调用额外打一条 warn，且接口仍然成功")
    void slowCallWarns(CapturedOutput output) {
        get("/audit/slow");

        assertThat(output).contains("耗时超过 1000 毫秒");
    }
}
