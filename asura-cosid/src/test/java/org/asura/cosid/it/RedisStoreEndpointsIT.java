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

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.json.JsonMapper;

/**
 * redis profile 的集成测试：同一套端点、同一套断言，只把存储换成 Redis。
 *
 * <p>这个类的存在是为了验证 README 里那句"换存储只改配置"——不是读一遍 yaml 觉得对，
 * 而是真起一个 Redis、真发号、真看槽位。
 *
 * <p>{@code spring.datasource.url} 被故意指到 {@code 127.0.0.1:1}（必然连不上）：
 * cosid 的 jdbc store 只要被创建就会去执行 initSchema，连不上就启动失败。
 * 所以这个测试通过 = **redis profile 下 cosid 完全没碰 MySQL**。
 * （单靠"不继承 MySQL 容器基类"证明不了这一点：默认 yaml 里的 url 仍然指向 3306，
 * 只是 Hikari 懒连接，看起来也是绿的。）
 *
 * <p>不断言槽位号与 JDBC 版一致：两个存储的分配顺序本来就不同，断那个等于把实现细节当契约。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("redis")
@TestPropertySource(properties = {
        "cosid.namespace=asura-cosid-it-redis",
        // 连不上的 MySQL：证明 cosid 在 redis profile 下没有引用 DataSource
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/none",
        "spring.datasource.hikari.connection-timeout=1000",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
})
class RedisStoreEndpointsIT extends AbstractRedisIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private Environment environment;

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void snowflakeWorksOnRedisStore() throws Exception {
        Map<String, Object> body = body(get("/api/ids/snowflake"));

        assertThat(((Number) body.get("id")).longValue()).isPositive();
        assertThat((String) body.get("text")).hasSize(11);
    }

    @Test
    void snowflakeIsStrictlyIncreasingOnRedisStore() throws Exception {
        long first = idOf(get("/api/ids/snowflake"));
        long second = idOf(get("/api/ids/snowflake"));

        assertThat(second).isGreaterThan(first);
    }

    @Test
    void batchIsUniqueOnRedisStore() throws Exception {
        List<?> ids = (List<?>) body(get("/api/ids/snowflake/batch?count=20")).get("ids");

        assertThat(ids).hasSize(20);
        Set<Object> unique = new HashSet<>(ids);
        assertThat(unique).hasSize(20);
    }

    /** 号段也从 Redis 领：id 从 1 开始连续，text 是补零形态加前缀。 */
    @Test
    void orderSegmentComesFromRedis() throws Exception {
        Map<String, Object> body = body(get("/api/ids/order"));
        long id = ((Number) body.get("id")).longValue();
        String text = (String) body.get("text");

        assertThat(id).isPositive();
        assertThat(text).isEqualTo("O-" + String.format("%06d", id));
    }

    /** Redis 同样是 SlotLeaseStore：槽位租约照常工作，只是没有 cosid_slot 那张表。 */
    @Test
    void machineSlotIsLeasedOnRedis() throws Exception {
        HttpResponse<String> response = get("/api/ids/machine");

        assertThat(response.statusCode()).isEqualTo(200);
        Map<String, Object> body = body(response);
        assertThat(body.get("namespace")).isEqualTo("asura-cosid-it-redis");
        assertThat(((Number) body.get("slot")).intValue()).isNotNegative();
        assertThat(((Number) body.get("ceiling")).longValue())
                .isGreaterThan(((Number) body.get("floor")).longValue());
    }

    /** 生成器画像要显示 store=redis，说明 order 真的指向了 Redis 而不是悄悄回落到 db。 */
    @Test
    void strategiesReportRedisStore() throws Exception {
        HttpResponse<String> response = get("/api/ids/strategies");

        assertThat(response.statusCode()).isEqualTo(200);
        List<Map<String, Object>> list = JSON.readValue(response.body(),
                JSON.getTypeFactory().constructCollectionType(List.class, Map.class));
        Map<String, String> stores = new java.util.HashMap<>();
        list.forEach(item -> stores.put((String) item.get("name"), String.valueOf(item.get("store"))));
        assertThat(stores).containsEntry("order", "redis");
    }

    private long idOf(HttpResponse<String> response) {
        return ((Number) body(response).get("id")).longValue();
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path);
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JSON.readValue(response.body(), Map.class);
    }
}