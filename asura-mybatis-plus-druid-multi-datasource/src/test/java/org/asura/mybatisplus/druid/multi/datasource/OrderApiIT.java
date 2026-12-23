package org.asura.mybatisplus.druid.multi.datasource;

import org.asura.mybatisplus.druid.multi.datasource.testsupport.AbstractMultiDataSourceIT;
import org.asura.mybatisplus.druid.multi.datasource.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层：三个库的读、跨库读组装、跨库写下单、错误码。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderApiIT extends AbstractMultiDataSourceIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerDataSources(registry, "api");
    }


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
    void rejectsDuplicateProductNameWithinOneOrder() {
        // 改造前：这条走到 t_order_item 的 uk_t_order_item_order_product，抛 DuplicateKeyException，
        // 被翻译成 409「订单号已存在」——订单号是对的，客户端只会反复改订单号
        HttpApi.Response response = api.post("/api/orders", """
                {"orderNo": "SO-API-DUPITEM", "userId": 1, "companyId": 1,
                 "items": [
                   {"productName": "机械键盘", "quantity": 1, "price": 199.00},
                   {"productName": "机械键盘", "quantity": 2, "price": 189.00}
                 ]}
                """);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.json().get("detail").asString()).contains("商品名不能重复");
        // 事务回滚，订单头与订单行都不能留下
        assertThat(api.get("/api/orders").body()).doesNotContain("SO-API-DUPITEM");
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

    @Test
    void unknownPathIsNotFoundNotServerError() {
        HttpApi.Response response = api.get("/api/no-such-path");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.json().get("title").asString()).isEqualTo("路径不存在");
        assertThat(response.json().get("detail").asString()).isEqualTo("路径不存在: /api/no-such-path");
    }

    @Test
    void wrongContentTypeIsUnsupportedMediaTypeNotServerError() {
        HttpApi.Response response = api.exchange("POST", "/api/orders", "text/plain", "hi");

        assertThat(response.status()).isEqualTo(415);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.json().get("title").asString()).isEqualTo("Content-Type 不支持");
        assertThat(response.json().get("detail").asString()).contains("text/plain");
    }

    @Test
    void wrongMethodIsMethodNotAllowedWithChineseDetail() {
        HttpApi.Response response = api.exchange("PUT", "/api/orders", null, null);

        assertThat(response.status()).isEqualTo(405);
        assertThat(response.json().get("title").asString()).isEqualTo("请求方法不支持");
        assertThat(response.json().get("detail").asString()).contains("PUT");
    }
    @Test
    @DisplayName("超长/超精度的字段是 400 而不是 500：列宽与精度必须在请求体这一层拦住")
    void rejectsValuesWiderThanColumns() {
        // 改前这四条全部 500「服务内部错误」：MySQL 的 Data too long / Out of range value
        // 冒到兜底处理器，调用方会按"服务故障"去重试和告警，实际是自己传了不合法的东西
        String tooLongOrderNo = "{\"orderNo\": \"" + "X".repeat(65) + "\", \"userId\": 1, \"companyId\": 1, "
                + "\"items\": [{\"productName\": \"a\", \"quantity\": 1, \"price\": 1.00}]}";
        String tooLongName = "{\"orderNo\": \"SO-LONG-N\", \"userId\": 1, \"companyId\": 1, "
                + "\"items\": [{\"productName\": \"" + "名".repeat(129) + "\", \"quantity\": 1, \"price\": 1.00}]}";
        String tooPrecisePrice = "{\"orderNo\": \"SO-BIG-P\", \"userId\": 1, \"companyId\": 1, "
                + "\"items\": [{\"productName\": \"a\", \"quantity\": 1, \"price\": 99999999999.99}]}";
        String hugeAmount = "{\"orderNo\": \"SO-BIG-Q\", \"userId\": 1, \"companyId\": 1, "
                + "\"items\": [{\"productName\": \"a\", \"quantity\": 2000000000, \"price\": 9999.99}]}";

        for (String body : new String[]{tooLongOrderNo, tooLongName, tooPrecisePrice, hugeAmount}) {
            HttpApi.Response response = api.post("/api/orders", body);
            assertThat(response.status()).as(body).isEqualTo(400);
            assertThat(response.body()).doesNotContain("服务内部错误");
        }
    }

}
