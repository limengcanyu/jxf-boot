package org.asura.mybatisplus.druid.dynamic.datasource;

import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.HttpApi;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 运行时开/删租户库。每条用例用不同的 key，避免顺序依赖。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.datasource.dynamic.datasource.platform.url=jdbc:h2:mem:it_admin_platform;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.dynamic.datasource.tenant_a.url=jdbc:h2:mem:it_admin_a;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.dynamic.datasource.tenant_b.url=jdbc:h2:mem:it_admin_b;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.tenant.url-template=jdbc:h2:mem:it_admin_{tenant};MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class TenantAdminIT {

    @LocalServerPort
    int port;

    @Test
    void registerCreatesDatabaseWithSchemaAndSeed() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response created = register(api, "fresh_co", "新公司");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("userCount").asLong()).isEqualTo(1);
        assertThat(created.json().get("pool").get("max").asInt()).isEqualTo(8);
        assertThat(api.get("/api/users", Map.of("X-Tenant-Id", "fresh_co")).json()).hasSize(1);
    }

    @Test
    void registerTwiceReturns409() {
        HttpApi api = new HttpApi(port);
        assertThat(register(api, "twice_co", "重复").status()).isEqualTo(201);

        HttpApi.Response duplicate = register(api, "twice_co", "重复");

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.isProblemJson()).isTrue();
    }

    @Test
    void invalidKeyReturns400() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = register(api, "Bad-Key!", "非法");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("errors").toString()).contains("租户 key");
    }

    @Test
    void removingTenantClosesIt() {
        HttpApi api = new HttpApi(port);
        register(api, "gone_co", "待下线");

        assertThat(api.delete("/api/tenants/gone_co", Map.of()).status()).isEqualTo(204);
        assertThat(api.get("/api/users", Map.of("X-Tenant-Id", "gone_co")).status()).isEqualTo(404);
    }

    @Test
    void builtinTenantCannotBeRemoved() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = api.delete("/api/tenants/tenant_a", Map.of());

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("内置租户库不允许下线");
    }

    @Test
    void tenantListShowsIsolationAndPoolMetrics() {
        HttpApi api = new HttpApi(port);

        var tenants = api.get("/api/tenants", Map.of()).json();

        assertThat(tenants).isNotEmpty();
        var platform = find(tenants, "platform");
        var tenantA = find(tenants, "tenant_a");
        assertThat(platform.get("userCount").asLong()).isEqualTo(2);
        assertThat(tenantA.get("userCount").asLong()).isEqualTo(3);
        // 池指标必须来自 Druid 真实池，而不是 ItemDataSource 包装层
        assertThat(platform.get("pool").get("max").asInt()).isEqualTo(8);
        assertThat(platform.get("pool").get("idle").asInt()).isGreaterThanOrEqualTo(1);
    }

    private HttpApi.Response register(HttpApi api, String key, String displayName) {
        return api.post("/api/tenants", """
                {"key":"%s","displayName":"%s"}""".formatted(key, displayName), Map.of());
    }

    private tools.jackson.databind.JsonNode find(tools.jackson.databind.JsonNode tenants, String key) {
        for (var tenant : tenants) {
            if (tenant.get("key").asString().equals(key)) {
                return tenant;
            }
        }
        throw new AssertionError("未找到租户：" + key);
    }
}
