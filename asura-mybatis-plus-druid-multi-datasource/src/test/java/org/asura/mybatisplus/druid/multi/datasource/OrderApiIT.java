package org.asura.mybatisplus.druid.multi.datasource;

import org.asura.mybatisplus.druid.multi.datasource.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层：三个库的读、跨库读组装、跨库写下单、错误码。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "asura.datasource.user.url=jdbc:h2:mem:it_api_user;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.company.url=jdbc:h2:mem:it_api_company;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.order.url=jdbc:h2:mem:it_api_order;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class OrderApiIT {

    @LocalServerPort
    int port;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
    }

    @Test
    void listsUsersFromUserDatabase() {
        HttpApi.Response response = api.get("/api/users");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json()).hasSize(3);
        assertThat(response.json().get(0).get("username").asString()).isEqualTo("alice");
    }

    @Test
    void listsCompaniesFromCompanyDatabase() {
        HttpApi.Response response = api.get("/api/companies");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json()).hasSize(2);
        assertThat(response.json().get(0).get("code").asString()).isEqualTo("C001");
    }

    @Test
    void readsOrderWithItsItems() {
        HttpApi.Response response = api.get("/api/orders/1");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("orderNo").asString()).isEqualTo("SO-20260101-0001");
        assertThat(response.json().get("items")).hasSize(2);
        assertThat(response.json().get("amount").asDouble()).isEqualTo(259.00);
    }

    @Test
    void assemblesCrossDatabaseDetail() {
        HttpApi.Response response = api.get("/api/orders/1/detail");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("order").get("orderNo").asString()).isEqualTo("SO-20260101-0001");
        assertThat(response.json().get("user").get("username").asString()).isEqualTo("alice");
        assertThat(response.json().get("company").get("code").asString()).isEqualTo("C001");
    }

    @Test
    void createsOrderAcrossTwoDatabases() {
        HttpApi.Response response = api.post("/api/orders", """
                {
                  "orderNo": "SO-API-1",
                  "userId": 1,
                  "companyId": 1,
                  "items": [
                    {"productName": "机械键盘", "quantity": 1, "price": 199.00},
                    {"productName": "鼠标垫", "quantity": 2, "price": 30.00}
                  ]
                }
                """);

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).startsWith("/api/orders/");
        assertThat(response.json().get("orderNo").asString()).isEqualTo("SO-API-1");
        assertThat(response.json().get("status").asString()).isEqualTo("CREATED");
        assertThat(response.json().get("amount").asDouble()).isEqualTo(259.00);
    }

    @Test
    void rejectsDuplicateOrderNoWithConflict() {
        String body = """
                {"orderNo": "SO-API-DUP", "userId": 1, "companyId": 1,
                 "items": [{"productName": "键盘", "quantity": 1, "price": 10.00}]}
                """;
        assertThat(api.post("/api/orders", body).status()).isEqualTo(201);

        HttpApi.Response duplicate = api.post("/api/orders", body);

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
        assertThat(duplicate.json().get("detail").asString()).contains("SO-API-DUP");
    }

    @Test
    void rejectsMalformedJsonWithBadRequest() {
        HttpApi.Response response = api.post("/api/orders", "{not-json");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.json().get("detail").asString()).isEqualTo("请求参数不合法");
    }

    @Test
    void rejectsNonNumericPathIdWithBadRequest() {
        HttpApi.Response response = api.get("/api/orders/abc");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.isProblemJson()).isTrue();
    }

    @Test
    void rejectsEmptyItemsWithFieldError() {
        HttpApi.Response response = api.post("/api/orders", """
                {"orderNo": "SO-API-BAD", "userId": 1, "companyId": 1, "items": []}
                """);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.json().get("errors").get("items")).isNotNull();
    }

    @Test
    void rejectsZeroQuantityWithFieldError() {
        HttpApi.Response response = api.post("/api/orders", """
                {"orderNo": "SO-API-BAD2", "userId": 1, "companyId": 1,
                 "items": [{"productName": "键盘", "quantity": 0, "price": 10.00}]}
                """);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors")).isNotNull();
    }

    @Test
    void returnsNotFoundForUnknownOrder() {
        HttpApi.Response response = api.get("/api/orders/9999");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isProblemJson()).isTrue();
    }

    @Test
    void returnsNotFoundForUnknownUserOnCreate() {
        HttpApi.Response response = api.post("/api/orders", """
                {"orderNo": "SO-API-NOUSER", "userId": 9999, "companyId": 1,
                 "items": [{"productName": "键盘", "quantity": 1, "price": 10.00}]}
                """);

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.json().get("detail").asString()).contains("用户");
    }

    @Test
    void cancelsOrderAndSecondCancelIsIdempotent() {
        HttpApi.Response created = api.post("/api/orders", """
                {"orderNo": "SO-API-CANCEL", "userId": 1, "companyId": 1,
                 "items": [{"productName": "键盘", "quantity": 1, "price": 99.00}]}
                """);
        String path = created.location();

        HttpApi.Response first = api.post(path + "/cancel", "");
        HttpApi.Response second = api.post(path + "/cancel", "");

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.json().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.json().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(second.json().get("version").asInt()).isEqualTo(first.json().get("version").asInt());
    }
}
