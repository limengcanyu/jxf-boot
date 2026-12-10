package org.asura.code.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 默认部署（{@code enabled=false}）下执行接口必须是"不存在"。
 *
 * <p>原先 {@code @ConditionalOnProperty} 缺失，两个接口默认就挂在公网上，等于开放远程代码执行。
 * 关掉之后路径没有映射，Spring 抛 {@code NoResourceFoundException}——
 * 这一条顺手验证兜底异常处理器没把它吞成 500。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("执行接口：默认关闭")
class ExecuteDisabledIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("默认配置下 /code 返回 404")
    void codeEndpointAbsent() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("javaCode", "public class A { }");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        ResponseEntity<Map> response = rest.postForEntity(
                "/api/java/execute/code", new HttpEntity<>(form, headers), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().get("code")).isEqualTo(404);
        assertThat(response.getBody().get("msg").toString()).contains("未开启");
    }

    @Test
    @DisplayName("关闭时健康检查仍然可用，开关不影响应用启动")
    void healthStillUp() {
        ResponseEntity<Map> response = rest.getForEntity("/actuator/health", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("status")).isEqualTo("UP");
    }
}