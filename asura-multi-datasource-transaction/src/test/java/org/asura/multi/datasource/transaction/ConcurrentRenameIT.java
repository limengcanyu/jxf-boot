package org.asura.multi.datasource.transaction;

import org.asura.test.container.AbstractMySQLMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 并发改名的对外语义：乐观锁冲突必须是 **409 可重试**，不能是 500。
 *
 * <p>改前实测（六并发打 {@code /platform-salary-item/rename}）：1 个 200、<b>5 个 500</b>，
 * body 是容器 {@code /error} 的 {@code {timestamp,status,error,trace}} 且带完整堆栈。
 * 数据是对的（version 递增、最后一次写入保留），但调用方看到 500 只会以为是服务挂了——
 * 这种"数据没错、语义错"的缺陷单测和覆盖率都发现不了，只有并发打真端口才暴露。</p>
 *
 * <p>断言两件事：①每个请求只能是 200 或 409，且 409 的 title 是「数据已被并发修改」；
 * ②不丢更新——最终 {@code version} 等于成功次数。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql(scripts = "/db/schema-mysql.sql")
@DisplayName("并发改名：冲突只能 409，不能 500")
class ConcurrentRenameIT extends AbstractMySQLMongoIntegrationTest {

    private static final int CONCURRENCY = 6;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.execute("delete from platform_salary_item");
    }

    private HttpResponse<String> rename(String itemCode, String newName) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/platform-salary-item/rename?itemCode=" + itemCode + "&itemName=" + newName))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求被中断", e);
        }
    }

    /** 一轮并发改名，返回 {成功数, 冲突数}；每个请求的对外形状都在这里断言。 */
    private int[] race(String itemCode, int concurrency) throws Exception {
        HttpRequest create = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/platform-salary-item?itemCode=" + itemCode + "&itemName=init"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        assertThat(client.send(create, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < concurrency; i++) {
                String name = "name" + i;
                Callable<HttpResponse<String>> task = () -> {
                    start.await();
                    return rename(itemCode, name);
                };
                futures.add(pool.submit(task));
            }
            start.countDown();

            int ok = 0;
            int conflict = 0;
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> response = future.get(30, TimeUnit.SECONDS);
                int status = response.statusCode();
                assertThat(status)
                        .as("并发改名只允许 200 或 409，实际 %s，body=%s", status, response.body())
                        .isIn(200, 409);
                if (status == 409) {
                    conflict++;
                    // 409 也必须是统一信封：problem+json、中文标题、不带堆栈
                    assertThat(response.headers().firstValue("Content-Type").orElse(""))
                            .startsWith("application/problem+json");
                    assertThat(response.body()).doesNotContain("org.springframework").doesNotContain("\"trace\"");
                    JsonNode json = MAPPER.readTree(response.body());
                    assertThat(json.get("title").asString()).isEqualTo("数据已被并发修改");
                    assertThat(json.get("detail").asString()).contains(itemCode);
                } else {
                    ok++;
                }
            }
            assertThat(ok).isPositive();
            assertThat(ok + conflict).isEqualTo(concurrency);

            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "select item_name, version from platform_salary_item where item_code = ?", itemCode);
            // 每次成功改名都把 version 加一，所以最终 version 一定等于成功次数——不丢更新
            assertThat(((Number) row.get("version")).intValue())
                    .as("version 应等于成功次数，row=%s", row)
                    .isEqualTo(ok);
            assertThat(row.get("item_name").toString()).startsWith("name");
            return new int[]{ok, conflict};
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("并发改名：要么 200 要么 409，没有 500，且 version 等于成功次数")
    void concurrentRenameYields409NotServerError() throws Exception {
        // 单轮可能整好都被串行执行掉（一个冲突都没发生），那样"409 形状"就没被验到。
        // 最多打三轮，只要有一轮出现冲突就说明验到了；三轮都没冲突说明这台机器上根本打不出竞争，
        // 那种情况下测试也是假绿，直接失败更好。
        int conflicts = 0;
        for (int round = 0; round < 3 && conflicts == 0; round++) {
            conflicts += race("RACE_ITEM_" + round, CONCURRENCY)[1];
        }
        assertThat(conflicts)
                .as("三轮 %d 并发都没出现一次乐观锁冲突，409 分支等于没验", 3 * CONCURRENCY)
                .isPositive();
    }
}