package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.support.HttpApi;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户接口的完整 HTTP 行为。
 * <p>
 * 每条用例造自己的数据，不依赖执行顺序；涉及种子数据的断言一律带过滤条件
 * （比如 summaries 用 keyword 只取目标用户），避免"别的用例插了行把目标挤出第一页"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:mp_user_crud;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
class UserCrudIT {

    @LocalServerPort
    int port;

    @Test
    void createReturns201WithGeneratedIdAndFilledTimestamps() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response created = api.post("/api/users", body("kate", 22, "kate@example.com"));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("id").asLong()).isPositive();
        assertThat(created.text("status")).isEqualTo("ACTIVE");
        // 自动填充：insert 时不传时间，回读必须有值
        assertThat(created.text("createdAt")).isNotBlank();
    }

    @Test
    void duplicateUsernameReturns409() {
        HttpApi api = new HttpApi(port);
        assertThat(api.post("/api/users", body("leo", 30, "leo@example.com")).status()).isEqualTo(201);

        HttpApi.Response duplicate = api.post("/api/users", body("leo", 31, "leo2@example.com"));

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
        assertThat(duplicate.text("detail")).contains("已被占用");
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = api.post("/api/users", body("m", 0, "bad"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors").toString())
                .contains("用户名需为")
                .contains("年龄最小 1")
                .contains("邮箱格式不正确");
    }

    @Test
    void updateIncrementsVersion() {
        HttpApi api = new HttpApi(port);
        long id = api.post("/api/users", body("nina", 25, "nina@example.com")).json().get("id").asLong();

        HttpApi.Response updated = api.put("/api/users/" + id, """
                {"age":26,"email":"nina2@example.com"}""");

        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.json().get("age").asInt()).isEqualTo(26);
        assertThat(updated.text("email")).isEqualTo("nina2@example.com");
        assertThat(updated.json().get("version").asLong()).isEqualTo(1);
    }

    @Test
    void disablingTwiceReturns409AndEnablingWorks() {
        HttpApi api = new HttpApi(port);
        long id = api.post("/api/users", body("oscar", 33, "oscar@example.com")).json().get("id").asLong();

        assertThat(api.post("/api/users/" + id + "/disable", "{}").text("status")).isEqualTo("DISABLED");
        assertThat(api.post("/api/users/" + id + "/disable", "{}").status()).isEqualTo(409);
        assertThat(api.post("/api/users/" + id + "/enable", "{}").text("status")).isEqualTo("ACTIVE");
    }

    @Test
    void deleteIsLogicalSoRowDisappearsFromApiButStaysInTable() {
        HttpApi api = new HttpApi(port);
        long id = api.post("/api/users", body("paul", 44, "paul@example.com")).json().get("id").asLong();

        assertThat(api.delete("/api/users/" + id).status()).isEqualTo(204);
        assertThat(api.get("/api/users/" + id).status()).isEqualTo(404);
        assertThat(api.get("/api/users?keyword=paul").json().get("total").asLong()).isZero();
    }

    @Test
    void pageFiltersByKeywordAndStatus() {
        HttpApi api = new HttpApi(port);
        api.post("/api/users", body("quinn", 51, "quinn@example.com"));

        HttpApi.Response page = api.get("/api/users?keyword=quinn&status=ACTIVE&page=1&size=10");

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.json().get("total").asLong()).isEqualTo(1);
        assertThat(page.json().get("items").get(0).get("username").asString()).isEqualTo("quinn");
    }

    @Test
    void summariesComeFromXmlJoinAndCountAddresses() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response alice = api.get("/api/users/summaries?keyword=alice");
        HttpApi.Response carol = api.get("/api/users/summaries?keyword=carol");

        assertThat(alice.status()).isEqualTo(200);
        assertThat(alice.json().get("items").get(0).get("addressCount").asLong()).isEqualTo(2);
        assertThat(carol.json().get("items").get(0).get("addressCount").asLong()).isZero();
    }

    @Test
    void auditLogRecordsOperatorAndStatementType() {
        HttpApi api = new HttpApi(port);
        api.post("/api/users", body("rita", 27, "rita@example.com"),
                Map.of("X-Operator-Id", "ops-1", "X-Operator-Name", "ops"));

        HttpApi.Response logs = api.get("/api/audit-logs?size=50");

        assertThat(logs.status()).isEqualTo(200);
        assertThat(logs.json().get("items").toString())
                .contains("\"operatorId\":\"ops-1\"")
                .contains("\"commandType\":\"INSERT\"")
                .contains("INSERT INTO t_user");
    }

    private String body(String username, int age, String email) {
        return """
                {"username":"%s","age":%d,"email":"%s"}""".formatted(username, age, email);
    }
}
