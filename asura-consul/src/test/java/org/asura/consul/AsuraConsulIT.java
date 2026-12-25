package org.asura.consul;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import org.asura.consul.controller.ConfigController;
import org.asura.test.Wait;
import org.asura.test.container.AbstractConsulIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Consul 配置中心与服务发现的端到端验证。
 *
 * <p>顺序有意义：前三条只读，最后一条会改 KV 再改回去。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AsuraConsulIT extends AbstractConsulIntegrationTest {

    private static final String KV_PATH = "config/asura-consul/data";

    private static final String BASE_CONFIG = """
            app:
              name: from-consul
              env: prod""";

    private static final String CHANGED_CONFIG = """
            app:
              name: hot-reloaded
              env: staging""";

    private static final JsonMapper MAPPER = JsonMapper.shared();

    /**
     * 全类共用一个客户端。
     *
     * <p>每个请求 {@code HttpClient.newHttpClient()} 是错的：每次都会新建连接池，而且从不 close，
     * 连接全部堆在 Consul 侧，攒到上限就返回
     * {@code 429 Your IP is issuing too many concurrent connections}——正文不是 JSON，
     * 上面那句 {@code readValue} 会抛 "Unrecognized token 'Your'"，看着像解析出错，其实是测试自己把连接打满了。</p>
     */
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /**
     * 必须在 Spring 上下文启动前把 KV 写好，否则 {@code spring.config.import} 读到的就是空。
     * 静态块比 {@code @BeforeAll} 更早，是唯一可靠的时机。
     */
    static {
        if (isDockerAvailable()) {
            putKv(KV_PATH, BASE_CONFIG);
        }
    }

    @LocalServerPort
    private int port;

    private ConfigController.ConfigView currentConfig() throws IOException {
        String json = get("http://localhost:" + port + "/config");
        return MAPPER.readValue(json, ConfigController.ConfigView.class);
    }

    @Test
    @Order(1)
    @DisplayName("配置来自 Consul，不是本地默认值")
    void configComesFromConsul() throws IOException {
        ConfigController.ConfigView view = currentConfig();

        assertThat(view.appName()).isEqualTo("from-consul");
        assertThat(view.env()).isEqualTo("prod");
    }

    @Test
    @Order(2)
    @DisplayName("服务注册到 Consul，端口与当前实例一致")
    void serviceIsRegistered() throws IOException {
        // 注册是 WebServerInitializedEvent 之后由 ConsulAutoServiceRegistration 异步发的：
        // 本机几乎瞬间完成，Linux runner 上容器/网络都慢，前一条用例跑完时 catalog 里还是空的。
        // 直接用一次 GET 当结论会让这条用例在 CI 上偶发失败（GitHub run 7b114896 就是这么红的），
        // 所以先轮询到出现条目，再断言字段。
        AtomicReference<List<Map<String, Object>>> lastCatalog = new AtomicReference<>(List.of());
        try {
            Wait.until(() -> {
                try {
                    String body = get(consulHttpUrl() + "/v1/catalog/service/asura-consul");
                    List<Map<String, Object>> services = MAPPER.readValue(body, new TypeReference<>() {
                    });
                    lastCatalog.set(services);
                    return services.stream()
                            .anyMatch(service -> "asura-consul".equals(service.get("ServiceName")));
                } catch (IOException e) {
                    return false;
                }
            }, Duration.ofSeconds(60), "60 秒内 catalog 里仍没有 asura-consul");
        } catch (AssertionError e) {
            throw new AssertionError("catalog 等不到注册条目，原始数据：" + lastCatalog.get(), e);
        }
        List<Map<String, Object>> services = lastCatalog.get();

        assertThat(services).anySatisfy(service -> {
            assertThat(service.get("ServiceName")).isEqualTo("asura-consul");
            assertThat(service.get("ServicePort")).isEqualTo(port);
            // 断言注册地址，而不只是端口：地址不对时 catalog 里照样有条目、端口也对，
            // 但 Consul 回连不到健康检查（Docker Desktop 上写成 192.168.x.x 就是这种症状），
            // 表现为 /v1/health/service?passing=true 永远为空——注册成功、发现不到。
            assertThat(service.get("ServiceAddress"))
                    .as("注册地址必须是 Consul 容器能回连的宿主地址，基类用 discovery.hostname 指定")
                    .isEqualTo("host.docker.internal");
        });
    }

    @Test
    @Order(2)
    @DisplayName("能被服务发现选中：Consul 里的健康检查是 passing，而不只是 catalog 里有条目")
    void instanceIsPassingTheHealthCheck() throws IOException {
        String raw = get(consulHttpUrl() + "/v1/health/service/asura-consul");
        List<Map<String, Object>> entries = MAPPER.readValue(raw, new TypeReference<>() {
        });

        assertThat(entries)
                .as("注册成功不等于能被发现：健康检查不 passing 时，客户端按 passing 过滤就查不到这个实例。原始：" + raw)
                .anySatisfy(entry -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> service = (Map<String, Object>) entry.get("Service");
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> checks = (List<Map<String, Object>>) entry.get("Checks");
                    assertThat(service.get("Service")).isEqualTo("asura-consul");
                    assertThat(checks).anySatisfy(check ->
                            assertThat(check.get("Status")).isEqualTo("passing"));
                });

        // 检查打的是 /actuator/health/readiness，这里验证这个分组真的存在且 UP：
        // 探针分组没打开时它是 404，注册上去的检查永远失败，实例永远 critical，等于静默下线。
        // 不能拿 /actuator/health 当检查目标——它聚合了 consul 自己的健康指标（默认不展示 component，
        // 但状态算进去了），Consul 一抖动所有实例同时 DOWN，等于自己把自己摘出发现列表。
        assertThat(get("http://localhost:" + port + "/actuator/health/readiness"))
                .as("readiness 分组必须可用")
                .contains("\"status\":\"UP\"");

        // 健康检查间隔 10s，注册后第一次检查要等一会儿才出结果，不能拿"刚注册的那一瞬间"当结论
        try {
            // 健康检查间隔 10 秒，首次检查本身要 10 秒左右；runner 上容器起得慢、IO 慢，
            // 40 秒实测会红（CI 日志里 instanceIsPassingTheHealthCheck 就是超时），给到 120 秒。
            Wait.until(() -> !passingInstances().isEmpty(), Duration.ofSeconds(120),
                    "120 秒内健康检查仍未 passing");
        } catch (AssertionError e) {
            throw new AssertionError("按 passing 过滤拿不到实例，Consul 原始数据：" + get(consulHttpUrl() + "/v1/health/service/asura-consul"), e);
        }
    }

    @Test
    @Order(3)
    @DisplayName("健康检查是 UP")
    void healthIsUp() throws IOException {
        assertThat(get("http://localhost:" + port + "/actuator/health")).contains("\"status\":\"UP\"");
    }

    @Test
    @Order(4)
    @DisplayName("改 Consul KV 后无需重启，@RefreshScope 的 Bean 自动重建")
    void configReloadsAfterKvChange() throws IOException {
        assertThat(currentConfig().appName()).isEqualTo("from-consul");

        putKv(KV_PATH, CHANGED_CONFIG);

        Wait.until(() -> "hot-reloaded".equals(readAppNameQuietly()),
                Duration.ofSeconds(30),
                "KV 变更后 30 秒内配置没有刷新");

        assertThat(currentConfig().env()).isEqualTo("staging");

        putKv(KV_PATH, BASE_CONFIG);
    }

    @Test
    @Order(5)
    @DisplayName("注册中心抖动时不自摘：readiness 仍 UP，而 /actuator/health 会挂住——这就是探针不能打它的原因")
    void consulOutageDoesNotTakeInstanceOutOfService() throws Exception {
        // 复用静态客户端：这里要的是"每个请求一个 5 秒上限"，请求级 timeout 已经给了，
        // 再 new 一个客户端只是又开一个连接池（而且永不 close），正是 §8 第 11 条踩过的坑。
        try {
            pauseConsul();

            // readiness 只反映"进程能不能接流量"，不含 consul 指标 → 注册中心抖动不会让实例被摘掉
            HttpResponse<String> readiness = HTTP.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health/readiness"))
                            .timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(readiness.statusCode())
                    .as("注册中心挂了不等于实例不能干活：readiness 必须还是 200，否则 Consul 一抖动所有实例同时被摘")
                    .isEqualTo(200);
            assertThat(readiness.body()).contains("\"status\":\"UP\"");

            // 聚合的 /actuator/health 会去问 Consul，而 ConsulHealthIndicator 没有自己的超时，
            // 实测 60 秒都不返回。拿它当 health-check-path，Consul 抖动时所有实例的检查同时超时，
            // 全部被判 critical——等于自己把自己摘出发现列表。
            assertThatThrownBy(() -> HTTP.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health"))
                            .timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()))
                    .as("/actuator/health 在 Consul 不可达时应当挂住；如果它能秒回，说明 consul 指标根本没参与聚合")
                    .isInstanceOf(HttpTimeoutException.class);
        } finally {
            resumeConsul();
        }

        // pause 不动 Consul 的内存与 Raft index，长轮询恢复后能直接续上——这验证了"抖动可自愈"
        putKv(KV_PATH, BASE_CONFIG);
        Wait.until(() -> "from-consul".equals(readAppNameQuietly()), Duration.ofSeconds(30),
                "Consul 恢复后 30 秒内配置没有自动刷回，watch 没接上");
    }

    private List<Map<String, Object>> passingInstances() {
        try {
            return MAPPER.readValue(get(consulHttpUrl() + "/v1/health/service/asura-consul?passing=true"),
                    new TypeReference<>() {
                    });
        } catch (IOException e) {
            return List.of();
        }
    }

    private String readAppNameQuietly() {
        try {
            return currentConfig().appName();
        } catch (IOException e) {
            return null;
        }
    }

    private static void putKv(String path, String yaml) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(consulHttpUrl() + "/v1/kv/" + path))
                    .PUT(HttpRequest.BodyPublishers.ofString(yaml))
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("写 Consul KV 失败：" + response.statusCode() + " " + response.body());
            }
        } catch (IOException e) {
            throw new IllegalStateException("写 Consul KV 失败", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("写 Consul KV 被中断", e);
        }
    }

    private static String get(String url) throws IOException {
        try {
            HttpResponse<String> response = HTTP.send(
                    HttpRequest.newBuilder(URI.create(url)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            // 不查状态码就会把 429/500 的正文当 JSON 往下传，报出来的是"解析失败"，看不出真实原因
            if (response.statusCode() / 100 != 2) {
                throw new IOException("请求 Consul 失败：" + response.statusCode() + " " + url
                        + " body=" + response.body());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("请求被中断：" + url, e);
        }
    }

}