package org.asura.admin.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.asura.admin.server.AsuraAdminServerApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 监控端与被监控端的端到端联通。
 *
 * <p>这个模块唯一值得测的就是"能不能注册上、注册上之后看得见什么"。
 * 原来的两条 {@code contextLoads} 测不出来：被监控端拿错启动类跑（自己也是监控端）、
 * 被监控端被默认登录页挡住（注册显示 UP 但只有一个端点），这两种故障下
 * 两个上下文都能正常启动。
 *
 * <p>所以这里在同一个 JVM 里真起两个上下文：监控端用随机端口，被监控端指过去，
 * 然后从监控端的 {@code /instances} 看它到底报了几个端点。
 *
 * <p>端口一律用命令行参数传入（{@code --server.port=...}），不能用
 * {@code SpringApplicationBuilder.properties()}——那是最低优先级的默认属性，
 * 会被 {@code application-client.yml} 里的 8159 盖掉，测试就去连一个没人监听的端口。
 */
class AdminClientRegistrationIT {

    private static final String USERNAME = "admin";
    private static final String PASSWORD = "asura";

    private static ConfigurableApplicationContext serverContext;
    private static ConfigurableApplicationContext clientContext;
    private static int serverPort;
    private static int clientPort;

    private static final TestRestTemplate ADMIN = new TestRestTemplate(USERNAME, PASSWORD);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeAll
    static void startBoth() throws IOException {
        serverContext = new SpringApplicationBuilder(AsuraAdminServerApplication.class)
                .run("--spring.profiles.active=server",
                        "--server.port=0",
                        "--spring.security.user.name=" + USERNAME,
                        "--spring.security.user.password=" + PASSWORD);
        serverPort = Integer.parseInt(
                serverContext.getEnvironment().getProperty("local.server.port", "0"));
        assertThat(serverPort).isPositive();

        clientPort = freePort();
        clientContext = new SpringApplicationBuilder(AsuraAdminClientApplication.class)
                .run("--spring.profiles.active=client",
                        "--server.port=" + clientPort,
                        "--spring.boot.admin.client.url=http://localhost:" + serverPort,
                        "--spring.boot.admin.client.username=" + USERNAME,
                        "--spring.boot.admin.client.password=" + PASSWORD,
                        "--spring.boot.admin.client.instance.service-url=http://localhost:" + clientPort,
                        "--spring.boot.admin.client.instance.management-base-url=http://localhost:" + clientPort);
    }

    @AfterAll
    static void stopBoth() {
        if (clientContext != null) {
            clientContext.close();
        }
        if (serverContext != null) {
            serverContext.close();
        }
    }

    @Test
    @DisplayName("被监控端注册到监控端后，监控端能看到它且状态是 UP")
    void clientRegistersAndIsUp() throws Exception {
        JsonNode instance = awaitRegisteredInstance();

        assertThat(instance.path("registration").path("name").asText()).isEqualTo("asura-admin-client");
        assertThat(instance.path("statusInfo").path("status").asText()).isEqualTo("UP");
    }

    @Test
    @DisplayName("被监控端只上报 health / info / metrics / loggers，不上报 beans、env、threaddump")
    void onlyWhitelistedEndpointsArePublished() throws Exception {
        JsonNode instance = awaitRegisteredInstance();

        List<String> ids = new ArrayList<>();
        instance.path("endpoints").forEach(endpoint -> ids.add(endpoint.path("id").asText()));

        assertThat(ids).contains("health", "info", "metrics", "loggers");
        // 这几项一旦暴露，打开控制台的人就能读到整个应用的 bean 结构、配置项和线程栈
        assertThat(ids).doesNotContain("beans", "env", "threaddump", "configprops", "heapdump");
    }

    @Test
    @DisplayName("被监控端自身不是监控端：没有 /instances，也没有控制台首页")
    void clientIsNotAnAdminServerItself() {
        // 早期版本用同一个启动类加 profile=client 起，8159 上是一个完整的 Spring Boot Admin
        assertThat(ADMIN.getForEntity("http://localhost:" + clientPort + "/instances", String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(ADMIN.getForEntity("http://localhost:" + clientPort + "/", String.class)
                .getStatusCode().value()).isEqualTo(404);
    }

    @Test
    @DisplayName("被监控端自己的业务接口可访问")
    void clientServesItsOwnApi() {
        String body = ADMIN.getForObject("http://localhost:" + clientPort + "/api/hello/rock", String.class);
        assertThat(body).contains("hello from asura-admin client").contains("rock");
    }

    /**
     * 等到实例出现且状态为 UP。
     *
     * <p>只等"列表非空"不够：注册请求一到，SBA 立刻插入一条记录，此时状态是 UNKNOWN，
     * 要等下一次健康探测才会变成 UP，端点列表也是在那之后才填满。
     */
    private JsonNode awaitRegisteredInstance() throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        String url = "http://localhost:" + serverPort + "/instances";
        HttpHeaders headers = new HttpHeaders();
        // 不带 Accept: application/json 时 SBA 会返回控制台的 HTML，解析 JSON 直接报 Unexpected character '<'
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        HttpEntity<Void> request = new HttpEntity<>(headers);

        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String body = ADMIN.exchange(url, HttpMethod.GET, request, String.class).getBody();
            if (body != null && body.length() > 2) {
                JsonNode instances = MAPPER.readTree(body);
                if (instances.isArray() && !instances.isEmpty()) {
                    last = instances.get(0);
                    if ("UP".equals(last.path("statusInfo").path("status").asText())) {
                        return last;
                    }
                }
            }
            Thread.sleep(500);
        }
        fail("30 秒内实例没有变成 UP，最后一次状态：" + (last == null ? "尚未注册" : last.toString()));
        return null;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

}