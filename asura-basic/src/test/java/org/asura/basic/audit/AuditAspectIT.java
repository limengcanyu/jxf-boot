package org.asura.basic.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审计切面必须真的打日志——整改前它是 debug 级别，而 root 是 INFO，
 * 整个演示跑下来一行都看不到。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("审计切面：类型、耗时、慢调用告警")
class AuditAspectIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("新增走完之后，日志里有类型名与耗时")
    void addIsAudited(CapturedOutput output) {
        var response = rest.getForEntity("/audit/add", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("data")).isEqualTo("success");
        assertThat(output).contains("操作审计 方法：addRecord 类型：新增 正常结束");
    }

    @Test
    @DisplayName("更新走的是另一个类型名")
    void updateIsAudited(CapturedOutput output) {
        rest.getForEntity("/audit/update", Map.class);

        assertThat(output).contains("操作审计 方法：updateRecord 类型：更新 正常结束");
    }

    @Test
    @DisplayName("慢调用额外打一条 warn，且接口仍然成功")
    void slowCallWarns(CapturedOutput output) {
        var response = rest.getForEntity("/audit/slow", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(output).contains("耗时超过 1000 毫秒");
    }
}
