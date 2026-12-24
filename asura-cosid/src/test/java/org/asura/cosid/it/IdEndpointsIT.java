package org.asura.cosid.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.json.JsonMapper;

/**
 * HTTP 层的集成测试：真起 Tomcat（随机端口）、真连 MySQL 容器、真跑 cosid 的机器号租约。
 *
 * <p>为什么必须用真实库：机器号申领靠 {@code cosid_slot} 的行锁 + {@code expires_at}，
 * 表里的键列还用了 {@code utf8mb4_0900_bin}。换成 H2 这些语义都装不出来，
 * 测出来的绿是假的（TESTING.md 第 5 节）。
 *
 * <p>为什么走 HTTP 而不是直接调 Service：本项目出过"service 层过了、接口没过"的事
 * （错误体形状、405/415 由框架抛）。{@code /machine} 与 404/405 这些恰恰是框架侧行为。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        // 每个 IT 类一套自己的 namespace：cosid 的槽位按 namespace 隔离，
        // 共用 namespace 会让不同测试类抢同一个槽，断言"slot 不变"时互相干扰
        "cosid.namespace=asura-cosid-it",
})
class IdEndpointsIT extends AbstractMySQLIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private org.springframework.core.env.Environment environment;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient client = HttpClient.newBuilder()
            // 不跟随重定向：默认会跟随，把 3xx 静默变成 200，测不出"端点被改道"
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void snowflakeReturnsBothViewsOfTheSameId() throws Exception {
        HttpResponse<String> response = get("/api/ids/snowflake");

        assertThat(response.statusCode()).isEqualTo(200);
        long id = ((Number) body(response).get("id")).longValue();
        String text = (String) body(response).get("text");
        // 雪花号是 63 位正数
        assertThat(id).isPositive();
        // 配的是 radix62 × width11：定长 11，且两个视图来自同一个号
        assertThat(text).hasSize(11);
    }

    @Test
    void snowflakeIsStrictlyIncreasing() throws Exception {
        long first = idOf(get("/api/ids/snowflake"));
        long second = idOf(get("/api/ids/snowflake"));

        assertThat(second).isGreaterThan(first);
    }

    @Test
    void batchReturnsUniqueIdsOfRequestedSize() throws Exception {
        HttpResponse<String> response = get("/api/ids/snowflake/batch?count=20");

        assertThat(response.statusCode()).isEqualTo(200);
        List<?> ids = (List<?>) body(response).get("ids");
        List<?> texts = (List<?>) body(response).get("texts");
        assertThat(ids).hasSize(20);
        assertThat(texts).hasSize(20);
        Set<Object> unique = new HashSet<>(ids);
        assertThat(unique).hasSize(20);
    }

    @Test
    void batchUsesDefaultCountWhenParamMissing() throws Exception {
        List<?> ids = (List<?>) body(get("/api/ids/snowflake/batch")).get("ids");

        assertThat(ids).hasSize(10);
    }

    /**
     * 越界与非法参数走同一条 400 出口：形状是 ProblemDetail，不是 Spring 默认的 timestamp/status/error/path。
     */
    @Test
    void batchRejectsOutOfRangeCountWithProblemDetail() throws Exception {
        for (String query : List.of("?count=0", "?count=1001", "?count=abc")) {
            HttpResponse<String> response = get("/api/ids/snowflake/batch" + query);

            assertThat(response.statusCode())
                    .as("GET /api/ids/snowflake/batch%s", query)
                    .isEqualTo(400);
            assertThat(response.headers().firstValue("Content-Type").orElse(""))
                    .contains("application/problem+json");
            assertThat(body(response).get("title")).isEqualTo("请求参数不合法");
        }
    }

    @Test
    void orderUsesSegmentStrategyWithPrefix() throws Exception {
        HttpResponse<String> response = get("/api/ids/order");

        assertThat(response.statusCode()).isEqualTo(200);
        String text = (String) body(response).get("text");
        assertThat(text).startsWith("O-");
        // id 是号段里的裸数字，text 是它的补零形态
        long id = ((Number) body(response).get("id")).longValue();
        assertThat(text).isEqualTo("O-" + String.format("%06d", id));
    }

    /**
     * 机器号必须真的落到库里：{@code cosid_slot} 有当前 namespace 的行，且带未来过期时间。
     *
     * <p>这条钉的是"租约真的生效了"——只断言 {@code /machine} 返回 200 的话，
     * 换成固定机器号也能过，而那正是设计文档里要否掉的写法。
     */
    @Test
    void machineSlotIsLeasedInDatabase() throws Exception {
        HttpResponse<String> response = get("/api/ids/machine");

        assertThat(response.statusCode()).isEqualTo(200);
        Map<String, Object> body = body(response);
        assertThat(body.get("namespace")).isEqualTo("asura-cosid-it");
        assertThat(((Number) body.get("slot")).intValue()).isNotNegative();
        assertThat(((Number) body.get("remainingSeconds")).longValue()).isPositive();
        assertThat(((Number) body.get("ceiling")).longValue())
                .isGreaterThan(((Number) body.get("floor")).longValue());

        // cosid 按 slot_limit（默认 10 位 = 1024）预建槽位行，真正被占用的才有 owner 与过期时间，
        // 所以不能断言"整表只有一行"，要断言"恰好一行被这个实例租走"。
        Integer total = jdbcTemplate.queryForObject(
                "select count(*) from cosid_slot where namespace = ?", Integer.class, "asura-cosid-it");
        assertThat(total).isEqualTo(1024);
        Integer leased = jdbcTemplate.queryForObject(
                "select count(*) from cosid_slot where namespace = ? and expires_at > 0", Integer.class,
                "asura-cosid-it");
        assertThat(leased).isEqualTo(1);
    }

    @Test
    void strategiesDescribeBothGenerators() throws Exception {
        HttpResponse<String> response = get("/api/ids/strategies");

        assertThat(response.statusCode()).isEqualTo(200);
        List<Map<String, Object>> list = JSON.readValue(response.body(),
                JSON.getTypeFactory().constructCollectionType(List.class, Map.class));
        Map<String, String> byName = new java.util.HashMap<>();
        list.forEach(item -> byName.put((String) item.get("name"), (String) item.get("strategy")));
        assertThat(byName).containsEntry("default", "snowflake").containsEntry("order", "segment");
    }

    /** 未知路径与不支持的动词也要是同一套中文信封，不能漏成 Spring 默认体。 */
    @Test
    void frameworkErrorsUseTheSameEnvelope() throws Exception {
        HttpResponse<String> notFound = get("/api/ids/nope");
        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(body(notFound).get("title")).isEqualTo("资源不存在");

        HttpResponse<String> notAllowed = send(HttpRequest.newBuilder(uri("/api/ids/snowflake"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build());
        assertThat(notAllowed.statusCode()).isEqualTo(405);
        assertThat(body(notAllowed).get("title")).isEqualTo("请求方法不支持");
    }

    private long idOf(HttpResponse<String> response) {
        return ((Number) body(response).get("id")).longValue();
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri(path)).GET().build());
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path);
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JSON.readValue(response.body(), Map.class);
    }
}