package org.asura.mybatisplus.druid.dynamic.datasource;

import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.AbstractTenantIT;
import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.HttpApi;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 租户数量上限单独一类：它会一直注册到上限，放在别的类里会污染同上下文的其他用例。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "asura.tenant.max-tenants=5")
class TenantLimitIT extends AbstractTenantIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerTenantDataSources(registry, "it_limit");
    }


    @LocalServerPort
    int port;

    @Test
    void tenantCountIsCapped() {
        HttpApi api = new HttpApi(port);

        // 已有 3 个内置库，上限 5：再开 2 个成功，第 3 个 409
        assertThat(register(api, "cap_one", "一").status()).isEqualTo(201);
        assertThat(register(api, "cap_two", "二").status()).isEqualTo(201);

        HttpApi.Response overflow = register(api, "cap_three", "三");

        assertThat(overflow.status()).isEqualTo(409);
        assertThat(overflow.body()).contains("租户数量已达上限");
    }

    private HttpApi.Response register(HttpApi api, String key, String displayName) {
        return api.post("/api/tenants", """
                {"key":"%s","displayName":"%s"}""".formatted(key, displayName), Map.of());
    }
}
