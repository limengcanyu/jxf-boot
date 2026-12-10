package org.asura.consul;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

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

    private static final ObjectMapper MAPPER = new ObjectMapper();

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
        String body = get(consulHttpUrl() + "/v1/catalog/service/asura-consul");
        List<Map<String, Object>> services = MAPPER.readValue(body, new TypeReference<>() {
        });

        assertThat(services).anySatisfy(service -> {
            assertThat(service.get("ServiceName")).isEqualTo("asura-consul");
            assertThat(service.get("ServicePort")).isEqualTo(port);
        });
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
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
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
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("请求被中断：" + url, e);
        }
    }

}