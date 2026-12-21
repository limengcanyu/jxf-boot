package org.asura.mybatisplus.sharding.jdbc;

import org.asura.mybatisplus.sharding.jdbc.testsupport.AbstractShardingIT;
import org.asura.mybatisplus.sharding.jdbc.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误信封的端到端口径：真端口、真分片库、裸 {@code HttpClient}。
 *
 * <p>断的不是"状态码对不对"（那太容易假绿），而是<b>每条错误的形状</b>：</p>
 * <ul>
 *   <li>{@code Content-Type} 必须是 {@code application/problem+json}——否则客户端解析不了；</li>
 *   <li>{@code title} 必须中文——同一个接口不能一半中文一半 {@code "Not Found"}；</li>
 *   <li>{@code type} 与 {@code instance} 必须非空——{@code ProblemDetail.forStatusAndDetail} 默认不给；</li>
 *   <li>body 里不能出现 {@code org.springframework} / {@code at java.base} / {@code "trace"}——
 *       那意味着请求落到了容器 {@code /error}，形状失控；</li>
 *   <li>分片键越界、金额超范围这类<b>调用方自己能改的输入</b>必须是 400，不是 500。</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpEnvelopeIT extends AbstractShardingIT {

    private static final String JSON = "application/json";

    private static final String PROBLEM_JSON = "application/problem+json";

    @DynamicPropertySource
    static void shardingProperties(DynamicPropertyRegistry registry) {
        registerShardingDataSources(registry, "it_envelope");
    }

    @LocalServerPort
    int port;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
    }

    @Test
    void businessNotFoundIsProblemJsonWithChineseTitle() {
        HttpApi.Response response = api.get("/api/orders/999999");

        assertProblem(response, 404, "资源不存在");
        assertThat(response.json().get("detail").asString()).isEqualTo("订单不存在：999999");
        assertThat(response.json().get("instance").asString()).isEqualTo("/api/orders/999999");
    }

    @Test
    void unknownPathIs404AndNamesMethodAndPath() {
        HttpApi.Response response = api.get("/api/nope");

        assertProblem(response, 404, "接口不存在");
        assertThat(response.json().get("detail").asString()).isEqualTo("接口不存在：GET /api/nope");
    }

    @Test
    void wrongMethodIs405AndListsTheSupportedOnes() {
        HttpApi.Response response = api.send("PUT", "/api/orders", "{}", JSON, JSON);

        assertProblem(response, 405, "请求方法不支持");
        assertThat(response.json().get("detail").asString()).contains("GET").contains("POST");
        assertThat(response.json().get("supported").isArray()).isTrue();
    }

    @Test
    void wrongContentTypeIs415InsteadOfContainerErrorPage() {
        HttpApi.Response response = api.send("POST", "/api/orders", "orderNo=X", "text/plain", JSON);

        assertProblem(response, 415, "请求体类型不支持");
        assertThat(response.json().get("detail").asString()).contains(JSON);
    }

    /**
     * 正常路径上 {@code Accept} 满足不了 → 406 信封（改前是 406 + 空 body）。
     *
     * <p>注意只有"请求本来能成功"时才会走到 406：错误响应写死了 {@code application/problem+json}，
     * 不再参与内容协商——所以下面第二个用例里，未知 {@code Accept} 打一个不存在的订单，
     * 拿到的是 404 信封而不是空 body，这比"406 什么都没说"更有用。</p>
     */
    @Test
    void unacceptableAcceptIs406WithABodyInsteadOfEmpty() {
        HttpApi.Response response = api.send("GET", "/api/orders?userId=7", null, null, "application/xml");

        assertProblem(response, 406, "无法产出客户端要求的格式");
        assertThat(response.json().get("producible").isArray()).isTrue();
    }

    @Test
    void unacceptableAcceptOnAnErrorStillGetsTheErrorEnvelope() {
        HttpApi.Response response = api.send("GET", "/api/orders/999999", null, null, "application/xml");

        assertProblem(response, 404, "资源不存在");
    }

    @Test
    void missingUserIdIs400() {
        HttpApi.Response response = api.get("/api/orders");

        assertProblem(response, 400, "缺少必要参数");
        assertThat(response.json().get("detail").asString()).contains("userId");
    }

    @Test
    void nonNumericUserIdIs400() {
        HttpApi.Response response = api.get("/api/orders?userId=abc");

        assertProblem(response, 400, "参数类型不正确");
        assertThat(response.json().get("detail").asString()).contains("abc").contains("Long");
    }

    @Test
    void malformedJsonIs400WithoutJacksonInternals() {
        HttpApi.Response response = api.send("POST", "/api/orders", "{\"orderNo\":}", JSON, JSON);

        assertProblem(response, 400, "请求体无法解析");
        assertThat(response.body()).doesNotContain("[Source:").doesNotContain("com.fasterxml");
    }

    @Test
    void negativeShardKeyIs400NotShardingRouteFailure() {
        HttpApi.Response response = api.get("/api/orders?userId=-1");

        assertProblem(response, 400, "请求参数不合法");
        assertThat(response.body()).doesNotContain("No sharding database route info");
    }

    @Test
    void negativeOrderIdIs400() {
        HttpApi.Response response = api.get("/api/orders/-1");

        assertProblem(response, 400, "请求参数不合法");
    }

    @Test
    void amountBeyondDecimalColumnIs400NotMysqlTruncation() {
        HttpApi.Response response = api.post("/api/orders",
                "{\"orderNo\":\"IT-ENV-BIG\",\"userId\":1,\"amount\":999999999999.99}");

        assertProblem(response, 400, "请求参数不合法");
        assertThat(response.body()).doesNotContain("Out of range").doesNotContain("DECIMAL");
    }

    @Test
    void duplicateOrderNoIs409() {
        api.post("/api/orders", "{\"orderNo\":\"IT-ENV-DUP\",\"userId\":5,\"amount\":1.00}");

        HttpApi.Response duplicate = api.post("/api/orders",
                "{\"orderNo\":\"IT-ENV-DUP\",\"userId\":6,\"amount\":1.00}");

        assertProblem(duplicate, 409, "资源状态冲突");
    }

    @Test
    void pageSizeGuardsAre400() {
        assertProblem(api.get("/api/orders/page?size=-1"), 400, "请求参数不合法");
        assertProblem(api.get("/api/orders/page?size=201"), 400, "请求参数不合法");
    }

    /** 信封四条硬口径 + 一条"没泄露内部细节"的兜底。 */
    private static void assertProblem(HttpApi.Response response, int status, String title) {
        assertThat(response.status()).as("状态码，body=%s", response.body()).isEqualTo(status);
        assertThat(response.isProblemJson()).as("Content-Type，实际是 %s", response.contentType()).isTrue();
        assertThat(response.contentType()).contains(PROBLEM_JSON);
        assertThat(response.json().get("title").asString()).as("标题必须中文").isEqualTo(title);
        assertThat(response.json().get("type").asString()).isEqualTo("about:blank");
        assertThat(response.json().get("instance").asString()).startsWith("/");
        assertThat(response.body())
                .as("错误响应不能带框架栈")
                .doesNotContain("org.springframework")
                .doesNotContain("at java.base")
                .doesNotContain("\"trace\"")
                .doesNotContain("Exception:");
    }
}