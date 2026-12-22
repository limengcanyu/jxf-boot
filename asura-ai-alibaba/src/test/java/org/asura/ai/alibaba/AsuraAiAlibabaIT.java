package org.asura.ai.alibaba;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * 真实 HTTP 集成测试。
 *
 * <p>走 {@code local} profile：不需要 API Key，Redis 指向不可用端口，
 * 断言的是"没有外部依赖时模块仍然可用"这一条底线。
 */
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.data.redis.port=1",
        "spring.ai.dashscope.api-key="
})
@AutoConfigureTestRestTemplate
class AsuraAiAlibabaIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    @DisplayName("健康检查返回 UP，并如实报告 Key 缺失与内存存储")
    void health() {
        ResponseEntity<Map> response = rest.getForEntity("/api/health", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "UP")
                .containsEntry("dashscope", "MISSING")
                .containsEntry("memoryStore", "MEMORY")
                .containsEntry("vectorStore", "MEMORY");
    }

    @Test
    @DisplayName("写入两条文档后，检索按相关度返回，且分数是数字")
    void storeThenSearch() {
        ResponseEntity<Map> stored = rest.postForEntity("/api/ai/embedding/store",
                Map.of("texts", List.of("成都今天有雨", "Kubernetes 调度原理"), "namespace", "it1"), Map.class);
        assertThat(stored.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stored.getBody()).containsEntry("count", 2);

        ResponseEntity<Map> searched = rest.getForEntity(
                "/api/ai/embedding/search?query={q}&namespace=it1", Map.class, "成都下雨吗");

        assertThat(searched.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> results = (List<Map<String, Object>>) searched.getBody().get("results");
        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().get("content")).isEqualTo("成都今天有雨");
        assertThat((Double) results.getFirst().get("score")).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("两个中文 namespace 在真实 HTTP 下互相隔离，不会因为清洗字符而串库")
    void cjkNamespacesAreIsolatedOverHttp() {
        rest.postForEntity("/api/ai/embedding/store",
                Map.of("texts", List.of("产品侧北京天气预报说明"), "namespace", "产品"), Map.class);
        rest.postForEntity("/api/ai/embedding/store",
                Map.of("texts", List.of("订单侧支付流程说明"), "namespace", "订单"), Map.class);

        ResponseEntity<Map> inProduct = rest.getForEntity(
                "/api/ai/embedding/search?query={q}&namespace={ns}", Map.class, "订单支付", "产品");
        ResponseEntity<Map> inOrder = rest.getForEntity(
                "/api/ai/embedding/search?query={q}&namespace={ns}", Map.class, "订单支付", "订单");

        assertThat(inProduct.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((Integer) inProduct.getBody().get("count")).isZero();
        assertThat((Integer) inOrder.getBody().get("count")).isPositive();
    }

    @Test
    @DisplayName("计算器工具在真实 HTTP 下算出 -4")
    void calculatorOverHttp() {
        ResponseEntity<Map> response = rest.postForEntity("/api/ai/agent/chat/tools",
                Map.of("message", "帮我算 1-2-3", "conversationId", "it2"), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("content", "1-2-3 = -4");
        assertThat(response.getBody()).containsEntry("conversationId", "it2");
    }

    @Test
    @DisplayName("图片与语音返回 501，而不是假的 200")
    void notImplemented() {
        assertThat(rest.postForEntity("/api/ai/image/generate", Map.of("prompt", "猫"), Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
        assertThat(rest.postForEntity("/api/ai/speech/tts", Map.of("text", "你好"), Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
    }

    @Test
    @DisplayName("未知路径 404，且不泄露内部异常文案")
    void unknownPath() {
        ResponseEntity<Map> response = rest.getForEntity("/hello", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("code", 404)
                .containsEntry("message", "接口不存在: /hello");
    }

    @Test
    @DisplayName("参数校验失败返回 400 且文案可读")
    void validationFailure() {
        ResponseEntity<Map> response = rest.postForEntity("/api/ai/embedding/store",
                Map.of("namespace", "it3"), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("message", "文本列表不能为空");
    }

    @Test
    @DisplayName("没有 Key 时对话接口 503，而不是把应用拖挂")
    void chatUnavailableWithoutKey() {
        ResponseEntity<Map> response = rest.postForEntity("/api/ai/chat",
                Map.of("message", "你好"), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).containsEntry("code", 503);
    }

    @Test
    @DisplayName("代理自述里天气工具被标为 mock")
    void agentInfoMarksMock() {
        ResponseEntity<Map> response = rest.getForEntity("/api/ai/agent/info", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> tools = (List<Map<String, Object>>) response.getBody().get("tools");
        assertThat(tools).filteredOn(tool -> "weather".equals(tool.get("name")))
                .singleElement()
                .satisfies(tool -> assertThat(tool.get("mock")).isEqualTo(true));
    }

    @Test
    @DisplayName("向量维度与配置一致")
    void embeddingDimension() {
        ResponseEntity<Map> response = rest.postForEntity("/api/ai/embedding",
                Map.of("texts", List.of("测试")), Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("dimension", 256);
    }
}