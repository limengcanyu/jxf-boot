package org.asura.ddd.structure.user;

import org.asura.ddd.structure.testsupport.HttpApi;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** 用户接口：注册、唯一性、校验、禁用后能否继续下单。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:ddd_user_api;MODE=MySQL;DB_CLOSE_DELAY=-1")
class UserApiIT {

    private static final String ADDRESS = """
            {"province":"浙江省","city":"杭州市","district":"西湖区","detail":"文三路 100 号","zipCode":"310000"}""";

    @LocalServerPort
    int port;

    @Test
    void registerReturnsCreatedWithGeneratedId() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response created = api.post("/api/users", register("carol", "carol@example.com"));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.text("id")).isNotBlank();
        assertThat(created.json().get("enabled").asBoolean()).isTrue();
        assertThat(api.get("/api/users/" + created.text("id")).text("username")).isEqualTo("carol");
    }

    @Test
    void duplicateUsernameAndEmailAreRejectedWith409() {
        HttpApi api = new HttpApi(port);
        api.post("/api/users", register("dave", "dave@example.com"));

        assertThat(api.post("/api/users", register("dave", "dave2@example.com")).status()).isEqualTo(409);
        assertThat(api.post("/api/users", register("dave2", "dave@example.com")).status()).isEqualTo(409);
    }

    @Test
    void invalidEmailIsRejectedWith400() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = api.post("/api/users", register("erin", "not-an-email"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors").toString()).contains("邮箱格式不正确");
    }

    @Test
    void unknownUserReturns404() {
        assertThat(new HttpApi(port).get("/api/users/no-such-user").status()).isEqualTo(404);
    }

    @Test
    void disabledUserCannotPlaceOrder() {
        HttpApi api = new HttpApi(port);
        String userId = api.post("/api/users", register("frank", "frank@example.com")).text("id");
        assertThat(api.post("/api/users/" + userId + "/disable").json().get("enabled").asBoolean()).isFalse();

        HttpApi.Response response = api.post("/api/orders", """
                {"userId":"%s","shippingAddress":%s,"items":[{"productId":"p3","quantity":1}]}"""
                .formatted(userId, ADDRESS));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.text("detail")).contains("已禁用");

        assertThat(api.post("/api/users/" + userId + "/enable").json().get("enabled").asBoolean()).isTrue();
    }

    @Test
    void updateProfileChangesPhoneAndAddress() {
        HttpApi api = new HttpApi(port);
        String userId = api.post("/api/users", register("grace", "grace@example.com")).text("id");

        String body = """
                {"email":"grace@example.com","countryCode":"+86","phoneNumber":"13900139000","address":%s}"""
                .formatted(ADDRESS.replace("文三路 100 号", "文三路 200 号"));
        HttpApi.Response response = api.put("/api/users/" + userId, body);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.text("phoneNumber")).isEqualTo("13900139000");
        assertThat(response.json().get("address").get("detail").asString()).isEqualTo("文三路 200 号");
    }

    private String register(String username, String email) {
        return """
                {"username":"%s","email":"%s","countryCode":"+86","phoneNumber":"13800138000","address":%s}"""
                .formatted(username, email, ADDRESS);
    }
}
