package org.asura.mybatisplus.sharding.jdbc;

import org.asura.mybatisplus.sharding.jdbc.testsupport.AbstractShardingIT;
import org.asura.mybatisplus.sharding.jdbc.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层：下单、查询、分页、取消、错误码、分片落点。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderApiIT extends AbstractShardingIT {

    @DynamicPropertySource
    static void shardingProperties(DynamicPropertyRegistry registry) {
        registerShardingDataSources(registry, "it_api");
    }

    @LocalServerPort
    int port;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
    }

    @Test
    void createsOrderAndReturnsLocation() {
        HttpApi.Response response = api.post("/api/orders",
                "{\"orderNo\":\"IT-API-1\",\"userId\":1,\"amount\":12.34}");

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).startsWith("/api/orders/");
        assertThat(response.json().get("id").asLong()).isPositive();
        assertThat(response.json().get("status").asString()).isEqualTo("CREATED");
    }

    @Test
    void rejectsDuplicateOrderNo() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-DUP\",\"userId\":2,\"amount\":1.00}");

        HttpApi.Response duplicate = api.post("/api/orders",
                "{\"orderNo\":\"IT-API-DUP\",\"userId\":3,\"amount\":1.00}");

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
    }

    @Test
    void whitespaceCannotBypassOrderNoUniqueness() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-WS\",\"userId\":2,\"amount\":1.00}");

        HttpApi.Response padded = api.post("/api/orders",
                "{\"orderNo\":\"  IT-API-WS  \",\"userId\":3,\"amount\":1.00}");

        // 不做归一化时这里会是 201：两条 order_no 在唯一索引眼里不同，同一张单被下了两次
        assertThat(padded.status()).isEqualTo(409);
        assertThat(padded.isProblemJson()).isTrue();
    }

    @Test
    void rejectsInvalidBodyWithFieldErrors() {
        HttpApi.Response response = api.post("/api/orders",
                "{\"orderNo\":\"\",\"userId\":0,\"amount\":0}");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors").has("orderNo")).isTrue();
        assertThat(response.json().get("errors").has("userId")).isTrue();
        assertThat(response.json().get("errors").has("amount")).isTrue();
    }

    @Test
    void readsCreatedOrderAndReturns404ForUnknownId() {
        long id = api.post("/api/orders", "{\"orderNo\":\"IT-API-READ\",\"userId\":4,\"amount\":2.00}")
                .json().get("id").asLong();

        HttpApi.Response found = api.get("/api/orders/" + id);
        HttpApi.Response missing = api.get("/api/orders/987654321");

        assertThat(found.status()).isEqualTo(200);
        assertThat(found.json().get("orderNo").asString()).isEqualTo("IT-API-READ");
        assertThat(missing.status()).isEqualTo(404);
    }

    @Test
    void pagesOrdersAndKeepsTotalConsistentWithCount() {
        for (int i = 0; i < 3; i++) {
            api.post("/api/orders", "{\"orderNo\":\"IT-API-PAGE-" + i + "\",\"userId\":" + (10 + i) + ",\"amount\":1.00}");
        }

        HttpApi.Response page = api.get("/api/orders/page?current=1&size=2");
        long count = api.get("/api/orders/count").json().asLong();

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.json().get("records").size()).isLessThanOrEqualTo(2);
        assertThat(page.json().get("total").asLong()).isEqualTo(count);
        assertThat(page.json().get("pages").asLong()).isEqualTo((count + 1) / 2);
    }

    @Test
    void listsOrdersOfOneUserThroughShardingKey() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-USER-A\",\"userId\":77,\"amount\":1.00}");
        api.post("/api/orders", "{\"orderNo\":\"IT-API-USER-B\",\"userId\":77,\"amount\":2.00}");

        HttpApi.Response response = api.get("/api/orders?userId=77");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json()).hasSize(2);
    }

    @Test
    void exposesDistributionOverFourPhysicalTables() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-SHARD\",\"userId\":5,\"amount\":3.00}");

        HttpApi.Response response = api.get("/api/orders/shards");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json().get("tables")).hasSize(4);
        long total = 0;
        for (var table : response.json().get("tables")) {
            total += table.get("rows").asLong();
        }
        assertThat(total).isEqualTo(api.get("/api/orders/count").json().asLong());
    }

    @Test
    void cancelIsIdempotentOverHttp() {
        long id = api.post("/api/orders", "{\"orderNo\":\"IT-API-CANCEL\",\"userId\":6,\"amount\":4.00}")
                .json().get("id").asLong();

        HttpApi.Response first = api.post("/api/orders/" + id + "/cancel", "");
        HttpApi.Response second = api.post("/api/orders/" + id + "/cancel", "");

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.json().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(second.json().get("status").asString()).isEqualTo("CANCELLED");
    }
}
