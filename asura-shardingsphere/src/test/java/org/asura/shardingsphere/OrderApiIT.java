package org.asura.shardingsphere;

import org.asura.shardingsphere.testsupport.HttpApi;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层：下单、查询、分页、取消、删除、错误码，以及分片信息接口。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("sharding-tables")
class OrderApiIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_api_db");
        registerDataSource(registry, "ds_0", "it_api");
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
                "{\"orderNo\":\"IT-API-CREATE\",\"userId\":1,\"amount\":12.34}");

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.location()).startsWith("/api/orders/");
        assertThat(response.json().get("id").asLong()).isPositive();
        assertThat(response.json().get("status").asString()).isEqualTo("CREATED");
    }

    /**
     * 写入与读回必须是同一个时刻。曾经因为连库参数写成 {@code serverTimezone=UTC}（而库里存的是本地时间），
     * 刚下单返回 10:43、再查一次变成 18:43——排序和对账都会把这单当成"未来的订单"，
     * 而单元测试全绿、覆盖率 100%，因为两侧的断言都只比较了自己构造的值。
     */
    @Test
    void createdAtRoundTripsWithoutTimezoneShift() {
        HttpApi.Response created = api.post("/api/orders",
                "{\"orderNo\":\"IT-API-TZ\",\"userId\":7,\"amount\":3.30}");
        String createdAt = created.json().get("createdAt").asString();

        HttpApi.Response fetched = api.get("/api/orders/" + created.json().get("id").asLong());

        assertThat(fetched.json().get("createdAt").asString()).isEqualTo(createdAt);
        assertThat(java.time.LocalDateTime.parse(createdAt))
                .isCloseTo(java.time.LocalDateTime.now(), org.assertj.core.api.Assertions.within(5, java.time.temporal.ChronoUnit.MINUTES));
    }

    @Test
    void rejectsDuplicateOrderNoWithConflict() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-DUP\",\"userId\":2,\"amount\":1.00}");

        HttpApi.Response duplicate = api.post("/api/orders",
                "{\"orderNo\":\"IT-API-DUP\",\"userId\":3,\"amount\":1.00}");

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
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
    void readsOrderAndReturns404ForUnknownId() {
        long id = api.post("/api/orders", "{\"orderNo\":\"IT-API-READ\",\"userId\":4,\"amount\":2.00}")
                .json().get("id").asLong();

        assertThat(api.get("/api/orders/" + id).status()).isEqualTo(200);
        assertThat(api.get("/api/orders/999").status()).isEqualTo(404);
    }

    @Test
    void listsByUserAndPagesThroughShards() {
        api.post("/api/orders", "{\"orderNo\":\"IT-API-LIST-1\",\"userId\":77,\"amount\":1.00}");
        api.post("/api/orders", "{\"orderNo\":\"IT-API-LIST-2\",\"userId\":77,\"amount\":1.00}");

        assertThat(api.get("/api/orders?userId=77").json()).hasSize(2);
        assertThat(api.get("/api/orders/page?current=1&size=10").json().get("total").asLong()).isPositive();
    }

    @Test
    void cancelsThenDeletes() {
        long id = api.post("/api/orders", "{\"orderNo\":\"IT-API-CANCEL\",\"userId\":5,\"amount\":3.00}")
                .json().get("id").asLong();

        assertThat(api.post("/api/orders/" + id + "/cancel", "").json().get("status").asString())
                .isEqualTo("CANCELLED");
        assertThat(api.delete("/api/orders/" + id).status()).isEqualTo(204);
        assertThat(api.get("/api/orders/" + id).status()).isEqualTo(404);
    }

    @Test
    void exposesRuleSetAndPhysicalDistribution() {
        HttpApi.Response info = api.get("/api/shards/info");

        assertThat(info.status()).isEqualTo(200);
        assertThat(info.json().get("ruleSet").asString()).isEqualTo("sharding-tables");
        assertThat(info.json().get("tables").isArray()).isTrue();
        assertThat(info.json().get("tables")).isNotEmpty();
    }
}
