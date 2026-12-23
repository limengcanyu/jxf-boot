package org.asura.database;

import org.asura.database.testsupport.AbstractDatabaseIT;
import org.asura.database.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 响应式 HTTP 契约（r2dbc profile）：真起容器、真连库，用 JDK HttpClient 打过去。
 *
 * <p>存在的理由不是"再测一遍 CRUD"，而是**同一份请求体在两种数据访问方式下要给出同一个状态码**。
 * 实测过的差异：31 个字符的姓名在 JDBC 侧被翻成 {@code DataIntegrityViolationException}（409），
 * 在 r2dbc 侧被翻成 {@code DataAccessResourceFailureException}（500）——同一张表、同一个约束，
 * 调用方看到两种结果。修法是把长度挡在请求体校验里，这个 IT 就是那道闸的回归。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("r2dbc")
class ReactiveUserApiIT extends AbstractDatabaseIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerR2dbc(registry, "it_r2dbc_api");
    }

    @LocalServerPort
    int port;

    @Autowired
    DatabaseClient databaseClient;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
        databaseClient.sql("DELETE FROM sys_user WHERE id >= 1000").then().block();
    }

    @Test
    void reportsActiveEngine() {
        HttpApi.Response response = api.get("/api/engine");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("engine").asString()).isEqualTo("r2dbc");
    }

    @Test
    void createsUserWithLocation() {
        HttpApi.Response response = api.post("/api/reactive/users",
                "{\"name\":\"王五\",\"age\":26,\"email\":\"rwangwu@example.com\"}");

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).startsWith("/api/reactive/users/");
        assertThat(response.json().get("id").asLong()).isGreaterThan(1000L);
    }

    @Test
    void rejectsTooLongNameWithFieldErrorNotServerError() {
        HttpApi.Response response = api.post("/api/reactive/users",
                "{\"name\":\"" + "a".repeat(31) + "\",\"age\":30,\"email\":\"rlong@example.com\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("name").asString()).contains("30");
        assertThat(response.json().get("title").asString()).isEqualTo("参数校验失败");
    }

    @Test
    void rejectsFractionalAgeInsteadOfTruncating() {
        HttpApi.Response response = api.post("/api/reactive/users",
                "{\"name\":\"小数\",\"age\":30.9,\"email\":\"rfloat@example.com\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("age").asString()).isEqualTo("字段类型不合法");
    }

    @Test
    void duplicateEmailIsConflict() {
        api.post("/api/reactive/users", "{\"name\":\"重复\",\"age\":20,\"email\":\"rdup@example.com\"}");

        HttpApi.Response response = api.post("/api/reactive/users",
                "{\"name\":\"重复二\",\"age\":21,\"email\":\"rdup@example.com\"}");

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.json().get("title").asString()).isEqualTo("数据冲突");
        assertThat(response.json().get("detail").asString()).contains("邮箱已存在");
    }

    /**
     * PUT 把 email 改成别人已占用的值，必须是 409 且提示"邮箱已存在"。
     *
     * <p>状态码原来就对（r2dbc 把 1062 翻成 {@code DuplicateKeyException}），错的是提示：
     * 回的是 handler 里写死的"email 已存在，请换一个邮箱"，与新增接口的"邮箱已存在：xxx"不是同一句、
     * 也不带具体值。真正会错状态码的是 JPA 那条路（400「长度超出或违反约束」），
     * 由 {@code JpaEngineIT} 的共用契约盯着。
     */
    @Test
    void updateToExistingEmailIsConflict() {
        api.post("/api/reactive/users", "{\"name\":\"甲\",\"age\":20,\"email\":\"rapi-a@example.com\"}");
        long id = api.post("/api/reactive/users",
                "{\"name\":\"乙\",\"age\":21,\"email\":\"rapi-b@example.com\"}").json().get("id").asLong();

        HttpApi.Response response = api.put("/api/reactive/users/" + id,
                "{\"name\":\"乙\",\"age\":21,\"email\":\"rapi-a@example.com\"}");

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.json().get("title").asString()).isEqualTo("数据冲突");
        assertThat(response.json().get("detail").asString()).contains("邮箱已存在");
        assertThat(api.get("/api/reactive/users/" + id).json().get("email").asString()).isEqualTo("rapi-b@example.com");
    }

    @Test
    void missingUserIsChineseNotFound() {
        HttpApi.Response response = api.get("/api/reactive/users/999999");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.json().get("title").asString()).isEqualTo("资源不存在");
        assertThat(response.json().get("detail").asString()).contains("999999");
    }

    @Test
    void nonNumericIdIsChinese() {
        HttpApi.Response response = api.get("/api/reactive/users/abc");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("detail").asString()).isEqualTo("参数 id 的值 [abc] 类型不合法");
    }

    /** r2dbc profile 下阻塞控制器没有注册：这个 404 也是契约的一部分（两套接口不共用路径）。 */
    @Test
    void blockingPathIsAbsentUnderR2dbc() {
        HttpApi.Response response = api.get("/api/users");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.json().get("detail").asString()).isEqualTo("资源不存在：/api/users");
    }
}