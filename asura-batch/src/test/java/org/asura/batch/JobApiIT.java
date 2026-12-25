package org.asura.batch;

import org.asura.batch.testsupport.HttpApi;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 契约：启动用 POST、重复启动 409、非法 runId 400、未知 job / 未知执行 404。
 *
 * <p>起真容器（RANDOM_PORT），不切片：{@code @WebMvcTest} 拿不到 Jackson 3 的序列化和
 * {@code ProblemDetail} 的支持，错误体断言会退化成 mock 自证。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "asura.batch.work-dir=target/it-work/api"
})
class JobApiIT extends AbstractMySQLIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbcClient;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
        jdbcClient.sql("DELETE FROM person").update();
    }

    @Test
    void listsRegisteredJobs() {
        HttpApi.Response response = api.get("/api/jobs");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().findValuesAsString("name"))
                .containsExactly("cleanupJob", "importPersonJob", "numberPipelineJob");
    }

    @Test
    void launchesJobAndReturnsCounters() {
        HttpApi.Response response = api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-1\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.text("jobName")).isEqualTo("importPersonJob");
        assertThat(response.text("runId")).isEqualTo("api-1");
        assertThat(response.text("status")).isEqualTo("COMPLETED");
        assertThat(response.json().get("writeCount").asInt()).isEqualTo(5);
    }

    @Test
    void generatesRunIdWhenBodyIsAbsent() {
        HttpApi.Response response = api.post("/api/jobs/cleanupJob/launch", "");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.text("runId")).isNotBlank();
    }

    @Test
    void duplicateRunIdIsConflict() {
        api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-dup\"}");

        HttpApi.Response response = api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-dup\"}");

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.text("title")).isEqualTo("请求冲突");
        // reason 由我们自己写：既带 runId 又告诉调用方下一步；框架原话和 Batch 参数对象的 toString 不许漏出去
        assertThat(response.text("detail"))
                .contains("api-dup")
                .contains("换一个 runId")
                .doesNotContain("identifying parameters")
                .doesNotContain("JobParameter{");
    }

    @Test
    void unknownPathIsChineseNotFound() {
        HttpApi.Response response = api.get("/api/nope");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.text("title")).isEqualTo("资源不存在");
        assertThat(response.text("detail")).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    void wrongMethodIsChinese() {
        HttpApi.Response response = api.delete("/api/jobs");

        assertThat(response.status()).isEqualTo(405);
        assertThat(response.text("title")).isEqualTo("请求方法不支持");
        assertThat(response.text("detail")).contains("DELETE");
    }

    @Test
    void unsupportedContentTypeIsChinese() {
        HttpApi.Response response = api.post("/api/jobs/importPersonJob/launch", "x", "text/plain");

        assertThat(response.status()).isEqualTo(415);
        assertThat(response.text("title")).isEqualTo("Content-Type 不支持");
        assertThat(response.text("detail")).contains("text/plain");
    }

    @Test
    void unsupportedAcceptIsChinese() {
        HttpApi.Response response = api.get("/api/jobs", "application/xml");

        assertThat(response.status()).isEqualTo(406);
        assertThat(response.text("title")).isEqualTo("无法满足 Accept");
        assertThat(response.text("detail")).contains("application/json");
    }

    @Test
    void nonNumericExecutionIdIsChinese() {
        HttpApi.Response response = api.get("/api/jobs/executions/abc");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("请求参数不合法");
        assertThat(response.text("detail")).isEqualTo("参数 executionId 的值 [abc] 类型不合法");
    }

    @Test
    void malformedJsonIsChinese() {
        HttpApi.Response response = api.post("/api/jobs/importPersonJob/launch", "{bad");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("请求体格式错误");
        assertThat(response.text("detail")).contains("请求体无法解析");
    }

    @Test
    void invalidRunIdIsBadRequestWithFieldError() {
        HttpApi.Response response = api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"bad id!\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("runId").asString()).contains("runId");
    }

    @Test
    void unknownJobIsNotFound() {
        HttpApi.Response response = api.post("/api/jobs/nope/launch", "{}");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.text("detail")).contains("nope");
    }

    @Test
    void returnsExecutionById() {
        HttpApi.Response launched = api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-get\"}");
        long executionId = launched.json().get("executionId").asLong();

        HttpApi.Response response = api.get("/api/jobs/executions/" + executionId);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("executionId").asLong()).isEqualTo(executionId);
        assertThat(response.text("status")).isEqualTo("COMPLETED");
        // 时间戳必须带时区，否则客户端按自己时区解析，"10:00 跑的"会被读成另一个时刻。
        // 偏移有两种合法写法：本地是 +08:00，CI 的 UTC 容器里是 Z——只认 +HH:MM 会让这条用例
        // 在时区不同的机器上莫名其妙地红（实测 runner 上就是 Z 结尾）。
        assertThat(response.json().get("startTime").asString()).matches(".+(Z|[+-]\\d{2}:\\d{2})$");
        // 两个字段必须存在（哪怕为空），客户端才不用做空判
        assertThat(response.json().get("failures").isArray()).isTrue();
        assertThat(response.json().get("jobContext").isObject()).isTrue();
    }

    @Test
    void unknownExecutionIsNotFound() {
        HttpApi.Response response = api.get("/api/jobs/executions/987654");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isProblemJson()).isTrue();
    }

    @Test
    void listsImportedPersons() {
        api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-persons\"}");

        HttpApi.Response response = api.get("/api/persons");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json()).hasSize(5);
        assertThat(response.json().get(0).get("firstName").asString()).isEqualTo("JILL");
    }

    @Test
    void listsExecutionsForJob() {
        api.post("/api/jobs/importPersonJob/launch", "{\"runId\":\"api-list\"}");

        HttpApi.Response response = api.get("/api/jobs/importPersonJob/executions");

        assertThat(response.status()).isEqualTo(200);
        // 至少这一次执行在列表里；同库里还有别的用例跑过的记录，所以不断言总数
        assertThat(response.json().findValuesAsString("runId")).contains("api-list");
        assertThat(response.json().get(0).get("executionId").asLong()).isPositive();
    }

    @Test
    void executionsOfUnknownJobIsNotFound() {
        HttpApi.Response response = api.get("/api/jobs/nope/executions");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.text("detail")).contains("nope");
    }
}
