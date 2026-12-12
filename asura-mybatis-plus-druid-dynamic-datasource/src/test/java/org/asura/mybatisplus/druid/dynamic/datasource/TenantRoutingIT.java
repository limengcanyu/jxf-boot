package org.asura.mybatisplus.druid.dynamic.datasource;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.service.TenantUserService;
import org.asura.mybatisplus.druid.dynamic.datasource.testsupport.HttpApi;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 路由行为的真 HTTP 测试：切库、隔离、{@code @DS} 优先级、未知租户、上下文不泄漏、并发不串库。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.datasource.dynamic.datasource.platform.url=jdbc:h2:mem:it_route_platform;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.dynamic.datasource.tenant_a.url=jdbc:h2:mem:it_route_a;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.dynamic.datasource.tenant_b.url=jdbc:h2:mem:it_route_b;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.tenant.url-template=jdbc:h2:mem:it_route_{tenant};MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class TenantRoutingIT {

    @LocalServerPort
    int port;

    @Autowired
    TenantUserService userService;

    @Test
    void headerSelectsTenantDatabase() {
        HttpApi api = new HttpApi(port);

        assertThat(tags(api, "platform")).containsOnly("platform");
        assertThat(tags(api, "tenant_a")).containsOnly("tenant_a");
        assertThat(tags(api, "tenant_b")).containsOnly("tenant_b");
    }

    @Test
    void missingHeaderFallsBackToPrimary() {
        HttpApi api = new HttpApi(port);

        assertThat(tags(api, null)).containsOnly("platform");
    }

    @Test
    void writeGoesOnlyToCurrentTenant() {
        HttpApi api = new HttpApi(port);

        int beforeB = tags(api, "tenant_b").size();
        int beforeA = tags(api, "tenant_a").size();
        int beforePlatform = tags(api, "platform").size();

        HttpApi.Response created = api.post("/api/users", """
                {"username":"routing_writer","displayName":"写入者"}""", Map.of("X-Tenant-Id", "tenant_b"));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.json().get("tenantTag").asString()).isEqualTo("tenant_b");

        assertThat(tags(api, "tenant_b")).hasSize(beforeB + 1).containsOnly("tenant_b");
        assertThat(tags(api, "tenant_a")).hasSize(beforeA).doesNotContain("routing_writer");
        assertThat(tags(api, "platform")).hasSize(beforePlatform).doesNotContain("routing_writer");
    }

    @Test
    void unknownTenantReturns404AndWritesNothing() {
        HttpApi api = new HttpApi(port);

        HttpApi.Response response = api.get("/api/users", Map.of("X-Tenant-Id", "hacker"));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.isProblemJson()).isTrue();
        assertThat(response.body()).contains("租户不存在：hacker");
    }

    @Test
    void dsAnnotationWinsOverRequestHeader() {
        HttpApi api = new HttpApi(port);

        JsonNode platformUsers = api.get("/api/platform/users", Map.of("X-Tenant-Id", "tenant_a")).json();

        assertThat(platformUsers).hasSize(2);
        platformUsers.forEach(user -> assertThat(user.get("tenantTag").asString()).isEqualTo("platform"));
    }

    @Test
    void contextDoesNotLeakBetweenRequests() {
        HttpApi api = new HttpApi(port);

        assertThat(tags(api, "tenant_a")).isNotEmpty().containsOnly("tenant_a");
        // 同一个 Tomcat 线程池，若 Filter 不清理就会继续读 tenant_a
        assertThat(tags(api, null)).isNotEmpty().containsOnly("platform");
    }

    @Test
    void concurrentCallsStayInTheirOwnDatabase() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                String key = (i % 2 == 0) ? "tenant_a" : "tenant_b";
                tasks.add(() -> TenantContext.callWith(key, () -> {
                    List<TenantUser> users = userService.list();
                    return !users.isEmpty() && users.stream().allMatch(u -> u.tenantTag().equals(key));
                }));
            }

            List<Future<Boolean>> results = pool.invokeAll(tasks, 30, TimeUnit.SECONDS);
            for (Future<Boolean> result : results) {
                assertThat(result.get()).as("每个线程查到的都必须是自己的库").isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private List<String> tags(HttpApi api, String tenant) {
        Map<String, String> headers = tenant == null ? Map.of() : Map.of("X-Tenant-Id", tenant);
        JsonNode users = api.get("/api/users", headers).json();
        List<String> tags = new ArrayList<>();
        users.forEach(user -> tags.add(user.get("tenantTag").asString()));
        return tags;
    }
}
