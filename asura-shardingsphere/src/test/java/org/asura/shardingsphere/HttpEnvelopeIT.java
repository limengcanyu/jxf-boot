package org.asura.shardingsphere;

import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.asura.shardingsphere.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误信封的端到端口径：真端口、真分片库、裸 {@code HttpClient}。
 *
 * <p>断的不是"状态码对不对"，而是<b>每条错误的形状</b>：{@code Content-Type} 必须是
 * {@code application/problem+json}、{@code title} 必须中文、{@code type}/{@code instance} 必须非空、
 * body 里不能出现 {@code org.springframework} / {@code at java.base} / {@code "trace"}
 * （出现就说明请求落到了容器 {@code /error}，形状失控）。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("sharding-tables")
class HttpEnvelopeIT extends AbstractShardingSphereIT {

    private static final String JSON = "application/json";

    private static final String PROBLEM_JSON = "application/problem+json";

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_env_db");
        registerDataSource(registry, "ds_0", "it_env");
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

    @Test
    void unacceptableAcceptOnASuccessPathIs406WithABody() {
        HttpApi.Response response = api.send("GET", "/api/orders/count", null, null, "application/xml");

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
    void negativeOrderIdIs400NotShardingTableRouteFailure() {
        HttpApi.Response response = api.get("/api/orders/-1");

        assertProblem(response, 400, "请求参数不合法");
        assertThat(response.body()).doesNotContain("No sharding table route info");
    }

    @Test
    void negativeUserIdIs400NotShardingRouteFailure() {
        HttpApi.Response response = api.get("/api/orders?userId=-1");

        assertProblem(response, 400, "请求参数不合法");
        assertThat(response.body()).doesNotContain("No sharding database route info");
    }

    @Test
    void amountBeyondDecimalColumnIs400NotMysqlTruncation() {
        HttpApi.Response response = api.post("/api/orders",
                "{\"orderNo\":\"IT-ENV-BIG\",\"userId\":1,\"amount\":999999999999.99}");

        assertProblem(response, 400, "请求参数不合法");
        assertThat(response.body()).doesNotContain("Out of range");
    }

    @Test
    void duplicateOrderNoIs409() {
        api.post("/api/orders", "{\"orderNo\":\"IT-ENV-DUP\",\"userId\":5,\"amount\":1.00}");

        HttpApi.Response duplicate = api.post("/api/orders",
                "{\"orderNo\":\"IT-ENV-DUP\",\"userId\":6,\"amount\":1.00}");

        assertProblem(duplicate, 409, "资源状态冲突");
    }

    @Test
    void invalidBodyListsFieldErrors() {
        HttpApi.Response response = api.post("/api/orders",
                "{\"orderNo\":\"\",\"userId\":0,\"amount\":0}");

        assertProblem(response, 400, "请求参数校验失败");
        assertThat(response.json().get("errors").get("orderNo").asString()).contains("orderNo");
    }

    @Test
    void pageSizeGuardsAre400() {
        assertProblem(api.get("/api/orders/page?size=-1"), 400, "请求参数不合法");
        assertProblem(api.get("/api/orders/page?size=201"), 400, "请求参数不合法");
    }

    @Test
    void unknownCustomerMobileIs404WithChineseTitle() {
        HttpApi.Response response = api.get("/api/customers/999999");

        assertProblem(response, 404, "资源不存在");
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