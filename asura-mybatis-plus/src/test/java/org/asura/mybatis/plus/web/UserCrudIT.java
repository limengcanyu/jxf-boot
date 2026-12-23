package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.testsupport.HttpApi;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户接口的完整 HTTP 行为。
 * <p>
 * 每条用例造自己的数据，不依赖执行顺序；涉及种子数据的断言一律带过滤条件
 * （比如 summaries 用 keyword 只取目标用户），避免"别的用例插了行把目标挤出第一页"。
 * <p>
 * 跑在 Testcontainers 起的真实 MySQL 上：JSON 中文、{@code LIKE CONCAT('%',?,'%')}、
 * 联表分页的 count 语句都得按 MySQL 的语义验证一遍。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserCrudIT extends AbstractMySQLIntegrationTest {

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
    void deletedUsernameCannotBeReusedAndFailsWith409() {
        HttpApi api = new HttpApi(port);
        long id = api.post("/api/users", body("zoe", 29, "zoe@example.com")).json().get("id").asLong();
        assertThat(api.delete("/api/users/" + id).status()).isEqualTo(204);

        HttpApi.Response recreate = api.post("/api/users", body("zoe", 29, "zoe2@example.com"));

        // 逻辑删除只把 deleted 置 1，行还在，uk_user_username 仍然占着这个名字；
        // 而 Service 的预检查走的是逻辑删除过滤后的查询（看不到这一行），所以真正拦住它的是数据库唯一键。
        // 结果必须是 409 而不是 500——这条守的是"DuplicateKeyException 一律翻译成 409"那个 catch。
        assertThat(recreate.status()).isEqualTo(409);
        assertThat(recreate.text("detail")).contains("已被占用");
        assertThat(api.get("/api/users?keyword=zoe").json().get("total").asLong()).isZero();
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

    /**
     * 中文操作人必须原样落库。
     *
     * <p>这条只能用裸 socket 发：JDK 的 HttpClient 会拒绝含非 ASCII 的头值，
     * 而浏览器/curl 会老老实实把 UTF-8 字节塞进去——容器再按 ISO-8859-1 解成乱码。
     * 要覆盖"服务端能还原"这件事，就得绕过 JDK 客户端的校验。
     */
    @Test
    void auditLogKeepsChineseOperatorName() throws Exception {
        String payload = body("zh_cn", 30, "zh_cn@example.com");
        sendRawUtf8Header("POST", "/api/users", payload, "X-Operator-Name", "测试员");

        HttpApi.Response logs = new HttpApi(port).get("/api/audit-logs?size=50");

        assertThat(logs.status()).isEqualTo(200);
        assertThat(logs.json().get("items").toString())
                .contains("\"operatorName\":\"测试员\"")
                .contains("\"operatorId\":\"ops-zh\"");
    }

    @Test
    void tooLongEmailIs400Not500AndNeverLeaksSql() {
        HttpApi api = new HttpApi(port);
        // local 64 + @ + 域名 64：能通过 @Email，但超过 VARCHAR(128)
        String tooLong = "a".repeat(64) + "@" + "b".repeat(60) + ".com";

        HttpApi.Response response = api.post("/api/users", body("olive", 30, tooLong));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors").toString()).contains("邮箱最长 128 个字符");
        assertThat(response.body()).doesNotContain("INSERT").doesNotContain("t_user").doesNotContain("Data too long");
    }

    @Test
    void disabledOwnerCannotAddAddress() {
        HttpApi api = new HttpApi(port);
        // 用户名不能和 pageFiltersByKeywordAndStatus 撞：同一个库、用例顺序不定，
        // 这里会把目标用户禁用掉，撞名会让那条 status=ACTIVE 的断言变成 0
        long id = api.post("/api/users", body("tina", 30, "tina@example.com")).json().get("id").asLong();
        assertThat(api.post("/api/users/" + id + "/disable", "{}").status()).isEqualTo(200);

        HttpApi.Response denied = api.post("/api/users/" + id + "/addresses", """
                {"receiver":"张三","phone":"13800138000","detail":"文三路 100 号"}""");

        // 409 而不是 201：读地址不受限（禁用也要能看自己已有的地址），但新增必须拦住
        assertThat(denied.status()).isEqualTo(409);
        assertThat(api.get("/api/users/" + id + "/addresses").body()).isEqualTo("[]");
    }

    @Test
    void tooLongAddressFieldsAre400Not500() {
        HttpApi api = new HttpApi(port);
        long id = api.post("/api/users", body("peggy", 31, "peggy@example.com")).json().get("id").asLong();

        HttpApi.Response receiverTooLong = api.post("/api/users/" + id + "/addresses", """
                {"receiver":"%s","phone":"13800138000","detail":"x"}""".formatted("名".repeat(33)));
        assertThat(receiverTooLong.status()).isEqualTo(400);
        assertThat(receiverTooLong.json().get("errors").toString()).contains("收货人最长 32 个字符");

        HttpApi.Response detailTooLong = api.post("/api/users/" + id + "/addresses", """
                {"receiver":"张三","phone":"13800138000","detail":"%s"}""".formatted("地".repeat(201)));
        assertThat(detailTooLong.status()).isEqualTo(400);
        assertThat(detailTooLong.json().get("errors").toString()).contains("详细地址最长 200 个字符");
    }

    @Test
    void likeWildcardIsLiteralInBothSearchEndpoints() {
        HttpApi api = new HttpApi(port);
        api.post("/api/users", body("q1", 20, "q1@example.com"));

        // 同一个关键词两个接口必须给同一个 total：% 是字面量而不是"匹配全部"
        assertThat(api.get("/api/users?keyword=%25").json().get("total").asLong()).isZero();
        assertThat(api.get("/api/users/summaries?keyword=%25").json().get("total").asLong()).isZero();
    }

    @Test
    void frameworkExitsAreChineseOverRealHttp() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response notFound = api.get("/api/nope");
        assertThat(notFound.status()).isEqualTo(404);
        assertThat(notFound.text("title")).isEqualTo("接口不存在");
        assertThat(notFound.text("detail")).isEqualTo("接口不存在：/api/nope");

        HttpApi.Response methodNotAllowed = api.delete("/api/users");
        assertThat(methodNotAllowed.status()).isEqualTo(405);
        assertThat(methodNotAllowed.text("title")).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.text("detail")).contains("DELETE").contains("POST");

        HttpApi.Response notAcceptable = api.get("/api/users", Map.of("Accept", "application/xml"));
        assertThat(notAcceptable.status()).isEqualTo(406);
        assertThat(notAcceptable.text("title")).isEqualTo("不支持的响应类型");
        assertThat(notAcceptable.isProblemJson()).isTrue();

        HttpApi.Response typeMismatch = api.get("/api/users/abc");
        assertThat(typeMismatch.status()).isEqualTo(400);
        assertThat(typeMismatch.text("title")).isEqualTo("请求参数格式错误");
        assertThat(typeMismatch.text("field")).isEqualTo("id");
    }

    @Test
    void unknownFieldIsRejectedInsteadOfSilentlyIgnored() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = api.post("/api/users", """
                {"username":"rex","userAge":30,"email":"rex@example.com"}""");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("请求体格式错误");
        assertThat(response.text("detail")).contains("未知字段").contains("userAge");
    }

    /** 裸 socket 发一个带非 ASCII 头值的请求；不解析响应，只让服务端把请求走完 */
    private void sendRawUtf8Header(String method, String path, String body,
                                   String headerName, String headerValue) throws IOException {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        request.writeBytes((method + " " + path + " HTTP/1.1\r\n").getBytes(StandardCharsets.US_ASCII));
        request.writeBytes(("Host: localhost:" + port + "\r\n").getBytes(StandardCharsets.US_ASCII));
        request.writeBytes("Content-Type: application/json\r\n".getBytes(StandardCharsets.US_ASCII));
        request.writeBytes("Connection: close\r\n".getBytes(StandardCharsets.US_ASCII));
        request.writeBytes("X-Operator-Id: ops-zh\r\n".getBytes(StandardCharsets.US_ASCII));
        request.writeBytes((headerName + ": ").getBytes(StandardCharsets.US_ASCII));
        request.writeBytes(headerValue.getBytes(StandardCharsets.UTF_8));
        request.writeBytes("\r\n".getBytes(StandardCharsets.US_ASCII));
        request.writeBytes(("Content-Length: " + bodyBytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        request.writeBytes(bodyBytes);

        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream().write(request.toByteArray());
            socket.getOutputStream().flush();
            socket.getInputStream().readAllBytes();
        }
    }

    private String body(String username, int age, String email) {
        return """
                {"username":"%s","age":%d,"email":"%s"}""".formatted(username, age, email);
    }
}
