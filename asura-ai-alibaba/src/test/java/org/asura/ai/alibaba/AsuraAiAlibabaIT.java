package org.asura.ai.alibaba;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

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
class AsuraAiAlibabaIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    /** GET 并把 JSON 当裸 Map 取回：这批断言只用到 containsEntry / get(key)。 */
    private EntityExchangeResult<Map> get(String uri, Object... vars) {
        RestTestClient.RequestHeadersSpec<?> ready = client.get().uri(uri, vars);
        return ready.exchange().expectBody(Map.class).returnResult();
    }

    /** POST JSON 体。 */
    private EntityExchangeResult<Map> post(String uri, Object body) {
        return client.post().uri(uri).contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange().expectBody(Map.class).returnResult();
    }

    @Test
    @DisplayName("健康检查返回 UP，并如实报告 Key 缺失与内存存储")
    void health() {
        EntityExchangeResult<Map> response = get("/api/health");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).containsEntry("status", "UP")
                .containsEntry("dashscope", "MISSING")
                .containsEntry("memoryStore", "MEMORY")
                .containsEntry("vectorStore", "MEMORY");
    }

    @Test
    @DisplayName("写入两条文档后，检索按相关度返回，且分数是数字")
    void storeThenSearch() {
        EntityExchangeResult<Map> stored = post("/api/ai/embedding/store",
                Map.of("texts", List.of("成都今天有雨", "Kubernetes 调度原理"), "namespace", "it1"));
        assertThat(stored.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(stored.getResponseBody()).containsEntry("count", 2);

        EntityExchangeResult<Map> searched = get(
                "/api/ai/embedding/search?query={q}&namespace=it1", "成都下雨吗");

        assertThat(searched.getStatus()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> results = (List<Map<String, Object>>) searched.getResponseBody().get("results");
        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().get("content")).isEqualTo("成都今天有雨");
        assertThat((Double) results.getFirst().get("score")).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("两个中文 namespace 在真实 HTTP 下互相隔离，不会因为清洗字符而串库")
    void cjkNamespacesAreIsolatedOverHttp() {
        post("/api/ai/embedding/store",
                Map.of("texts", List.of("产品侧北京天气预报说明"), "namespace", "产品"));
        post("/api/ai/embedding/store",
                Map.of("texts", List.of("订单侧支付流程说明"), "namespace", "订单"));

        EntityExchangeResult<Map> inProduct = get(
                "/api/ai/embedding/search?query={q}&namespace={ns}", "订单支付", "产品");
        EntityExchangeResult<Map> inOrder = get(
                "/api/ai/embedding/search?query={q}&namespace={ns}", "订单支付", "订单");

        assertThat(inProduct.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat((Integer) inProduct.getResponseBody().get("count")).isZero();
        assertThat((Integer) inOrder.getResponseBody().get("count")).isPositive();
    }

    @Test
    @DisplayName("计算器工具在真实 HTTP 下算出 -4")
    void calculatorOverHttp() {
        EntityExchangeResult<Map> response = post("/api/ai/agent/chat/tools",
                Map.of("message", "帮我算 1-2-3", "conversationId", "it2"));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).containsEntry("content", "1-2-3 = -4");
        assertThat(response.getResponseBody()).containsEntry("conversationId", "it2");
    }

    @Test
    @DisplayName("图片与语音返回 501，而不是假的 200")
    void notImplemented() {
        assertThat(post("/api/ai/image/generate", Map.of("prompt", "猫"))
                .getStatus()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
        assertThat(post("/api/ai/speech/tts", Map.of("text", "你好"))
                .getStatus()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
    }

    @Test
    @DisplayName("未知路径 404，且不泄露内部异常文案")
    void unknownPath() {
        EntityExchangeResult<Map> response = get("/hello");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseBody()).containsEntry("code", 404)
                .containsEntry("message", "接口不存在: /hello");
    }

    @Test
    @DisplayName("参数校验失败返回 400 且文案可读")
    void validationFailure() {
        EntityExchangeResult<Map> response = post("/api/ai/embedding/store",
                Map.of("namespace", "it3"));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody()).containsEntry("message", "文本列表不能为空");
    }

    @Test
    @DisplayName("没有 Key 时对话接口 503，而不是把应用拖挂")
    void chatUnavailableWithoutKey() {
        EntityExchangeResult<Map> response = post("/api/ai/chat",
                Map.of("message", "你好"));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getResponseBody()).containsEntry("code", 503);
    }

    @Test
    @DisplayName("代理自述里天气工具被标为 mock")
    void agentInfoMarksMock() {
        EntityExchangeResult<Map> response = get("/api/ai/agent/info");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> tools = (List<Map<String, Object>>) response.getResponseBody().get("tools");
        assertThat(tools).filteredOn(tool -> "weather".equals(tool.get("name")))
                .singleElement()
                .satisfies(tool -> assertThat(tool.get("mock")).isEqualTo(true));
    }

    @Test
    @DisplayName("向量维度与配置一致")
    void embeddingDimension() {
        EntityExchangeResult<Map> response = post("/api/ai/embedding",
                Map.of("texts", List.of("测试")));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseBody()).containsEntry("dimension", 256);
    }
}