package org.asura.database;

import org.asura.database.testsupport.AbstractDatabaseIT;
import org.asura.database.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 契约（jdbc profile）：201 + Location、409、400 带字段错误、404、204。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("jdbc")
class UserApiIT extends AbstractDatabaseIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerJdbc(registry, "it_api");
    }

    @LocalServerPort
    int port;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
    }

    @Test
    void reportsActiveEngine() {
        HttpApi.Response response = api.get("/api/engine");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("engine").asString()).isEqualTo("jdbc");
    }

    @Test
    void listsSeededUsers() {
        assertThat(api.get("/api/users").json()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void createsUserWithLocation() {
        HttpApi.Response response = api.post("/api/users",
                "{\"name\":\"王五\",\"age\":26,\"email\":\"wangwu@example.com\"}");

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).startsWith("/api/users/");
        assertThat(response.json().get("id").asLong()).isGreaterThan(1000L);
    }

    @Test
    void rejectsDuplicateEmail() {
        api.post("/api/users", "{\"name\":\"钱六\",\"age\":20,\"email\":\"qianliu@example.com\"}");

        HttpApi.Response duplicate = api.post("/api/users",
                "{\"name\":\"钱六二\",\"age\":21,\"email\":\"qianliu@example.com\"}");

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
    }

    /**
     * PUT 把 email 改成别人已占用的值：服务层的存在性检查拦不住这种情况（它只查"新 email 是否已存在"，
     * 而这里是改自己的行），最终由数据库唯一索引拦下，必须翻译成 409 而不是 500。
     */
    @Test
    void rejectsUpdateToExistingEmailWithConflict() {
        long id = api.post("/api/users", "{\"name\":\"周八\",\"age\":33,\"email\":\"zhouba@example.com\"}")
                .json().get("id").asLong();

        HttpApi.Response conflict = api.put("/api/users/" + id,
                "{\"name\":\"周八\",\"age\":33,\"email\":\"jone@example.com\"}");

        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.isProblemJson()).isTrue();
        assertThat(api.get("/api/users/" + id).json().get("email").asString()).isEqualTo("zhouba@example.com");
    }

    @Test
    void rejectsInvalidBodyWithFieldErrors() {
        HttpApi.Response response = api.post("/api/users", "{\"name\":\"\",\"age\":999,\"email\":\"bad\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().has("name")).isTrue();
        assertThat(response.json().has("age")).isTrue();
        assertThat(response.json().has("email")).isTrue();
    }

    @Test
    void updatesAndDeletes() {
        long id = api.post("/api/users", "{\"name\":\"孙七\",\"age\":30,\"email\":\"sunqi@example.com\"}")
                .json().get("id").asLong();

        assertThat(api.put("/api/users/" + id,
                "{\"name\":\"孙七七\",\"age\":31,\"email\":\"sunqi@example.com\"}").json().get("name").asString())
                .isEqualTo("孙七七");
        assertThat(api.delete("/api/users/" + id).status()).isEqualTo(204);
        assertThat(api.get("/api/users/" + id).status()).isEqualTo(404);
    }

    /**
     * 表结构是 {@code VARCHAR(30)}。不校验长度时，31 个字符的姓名会一路落到库里：
     * JDBC 侧被翻成 {@code DataIntegrityViolationException}（原来回 409「请检查唯一字段」），
     * r2dbc 侧被翻成 {@code DataAccessResourceFailureException}（回 500）。同一个请求两种状态码。
     * 接口层挡住之后，四套实现都是 400 + 字段名。
     */
    @Test
    void rejectsTooLongNameWithFieldError() {
        HttpApi.Response response = api.post("/api/users",
                "{\"name\":\"" + "a".repeat(31) + "\",\"age\":30,\"email\":\"long@example.com\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("name").asString()).contains("30");
        assertThat(response.json().get("title").asString()).isEqualTo("参数校验失败");
    }

    /** {@code age} 是 Integer：浮点默认被静默截断成整数，校验注解轮不到。 */
    @Test
    void rejectsFractionalAgeInsteadOfTruncating() {
        HttpApi.Response response = api.post("/api/users",
                "{\"name\":\"小数\",\"age\":30.9,\"email\":\"float@example.com\"}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("age").asString()).isEqualTo("字段类型不合法");
        assertThat(response.json().get("title").asString()).isEqualTo("请求体格式错误");
    }

    @Test
    void unknownPathIsChineseNotFound() {
        HttpApi.Response response = api.get("/api/nope");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.json().get("title").asString()).isEqualTo("资源不存在");
        assertThat(response.json().get("detail").asString()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    void wrongMethodIsChinese() {
        HttpApi.Response response = api.post("/api/users/1", "{}", "application/json");

        assertThat(response.status()).isEqualTo(405);
        assertThat(response.json().get("title").asString()).isEqualTo("请求方法不支持");
        assertThat(response.json().get("detail").asString()).contains("POST");
    }

    @Test
    void unsupportedContentTypeIsChinese() {
        HttpApi.Response response = api.post("/api/users", "x", "text/plain");

        assertThat(response.status()).isEqualTo(415);
        assertThat(response.json().get("title").asString()).isEqualTo("Content-Type 不支持");
        assertThat(response.json().get("detail").asString()).contains("text/plain");
    }

    @Test
    void unsupportedAcceptIsChinese() {
        HttpApi.Response response = api.get("/api/users", "application/xml");

        assertThat(response.status()).isEqualTo(406);
        assertThat(response.json().get("title").asString()).isEqualTo("无法满足 Accept");
        assertThat(response.json().get("detail").asString()).contains("application/json");
    }

    @Test
    void nonNumericIdIsChinese() {
        HttpApi.Response response = api.get("/api/users/abc");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("detail").asString()).isEqualTo("参数 id 的值 [abc] 类型不合法");
    }

    @Test
    void malformedJsonIsChinese() {
        HttpApi.Response response = api.post("/api/users", "{bad");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("title").asString()).isEqualTo("请求体格式错误");
        assertThat(response.json().get("detail").asString()).contains("请求体无法解析");
    }

    @Test
    void duplicateEmailTellClientWhatToDo() {
        api.post("/api/users", "{\"name\":\"重复\",\"age\":20,\"email\":\"dup@example.com\"}");

        HttpApi.Response response = api.post("/api/users",
                "{\"name\":\"重复二\",\"age\":21,\"email\":\"dup@example.com\"}");

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.json().get("title").asString()).isEqualTo("数据冲突");
        assertThat(response.json().get("detail").asString()).contains("邮箱已存在", "dup@example.com");
    }
}
