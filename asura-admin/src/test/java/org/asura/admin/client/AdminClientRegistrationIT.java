package org.asura.admin.client;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.asura.admin.server.AsuraAdminServerApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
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

    private static final String BASIC = "Basic " + Base64.getEncoder()
            .encodeToString((USERNAME + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));

    /** 带凭据的客户端：Basic 认证靠默认请求头预置，等价于以前"构造时就带上用户名口令"的写法。 */
    private static final RestTestClient ADMIN = RestTestClient.bindToServer()
            .defaultHeader("Authorization", BASIC)
            .build();

    /** 匿名：验"没有凭据时会被拒"。 */
    private static final RestTestClient ANONYMOUS = RestTestClient.bindToServer().build();

    private static final JsonMapper MAPPER = JsonMapper.shared();

    private static int status(RestTestClient client, String url) {
        return client.get().uri(url).exchange()
                .expectBody(String.class).returnResult().getStatus().value();
    }

    private static String asText(RestTestClient client, String url) {
        return client.get().uri(url).exchange()
                .expectBody(String.class).returnResult().getResponseBody();
    }

    /**
     * 控制台侧的请求客户端。
     *
     * <p>提到字段而不是在方法里 {@code newHttpClient()}：这个方法要连着发 3 个请求，
     * 每次新建都是一个独立连接池，且没有 close 的时机。卫生检查对"方法内建池"一律报点，
     * 这里本来就该复用。
     */
    private static final HttpClient CONSOLE = HttpClient.newHttpClient();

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

        clientContext = startClientOnFreePort();
    }

    /**
     * 起被监控端，撞上端口被抢就换一个端口重来。
     *
     * <p>被监控端必须先知道自己的端口（要写进注册给监控端的 service-url / management-base-url），
     * 所以只能用 {@code freePort()} 先探再绑，天生有 TOCTOU 空窗：探到 53977 之后、Tomcat 真正 bind
     * 之前，这个端口可能被同机的其它进程拿走。机器上同时跑着别的构建与容器时，这个空窗会被放大——
     * run 里就撞上了 {@code PortInUseException: Port 53977 is already in use}，一条 IT 直接 ERROR，
     * 而代码一行没错。</p>
     *
     * <p>只重试 bind 冲突这一类；真回归（配置没生效、bean 接错）必须立刻红，不能被重试吞掉。</p>
     */
    private static ConfigurableApplicationContext startClientOnFreePort() throws IOException {
        Exception last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            int port = freePort();
            try {
                ConfigurableApplicationContext context = new SpringApplicationBuilder(
                        AsuraAdminClientApplication.class)
                        .run("--spring.profiles.active=client",
                                "--server.port=" + port,
                                "--spring.boot.admin.client.url=http://localhost:" + serverPort,
                                "--spring.boot.admin.client.username=" + USERNAME,
                                "--spring.boot.admin.client.password=" + PASSWORD,
                                "--spring.boot.admin.client.instance.service-url=http://localhost:" + port,
                                "--spring.boot.admin.client.instance.management-base-url=http://localhost:" + port);
                clientPort = port;
                return context;
            } catch (RuntimeException e) {
                if (!isPortConflict(e)) {
                    throw e;
                }
                last = e;
                if (attempt > 1) {
                    try {
                        Thread.sleep(50L * attempt);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        throw new IllegalStateException("连续 5 次都撞上端口冲突，端口 " + clientPort + " 一直被抢占", last);
    }

    /** 顺着 cause 链找 bind 冲突；Spring 把 Tomcat 的 BindException 包了三层。 */
    private static boolean isPortConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.BindException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null && msg.contains("Address already in use")) {
                return true;
            }
        }
        return false;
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
    @DisplayName("被监控端自家不是监控端：带凭据访问 /instances 和 / 都是 404")
    void clientIsNotAnAdminServerItself() {
        // 早期版本用同一个启动类加 profile=client 起，8159 上是一个完整的 Spring Boot Admin
        assertThat(status(ADMIN, "http://localhost:" + clientPort + "/instances")).isEqualTo(404);
        assertThat(status(ADMIN, "http://localhost:" + clientPort + "/")).isEqualTo(404);
    }

    @Test
    @DisplayName("被监控端的 actuator 不再裸奔：匿名 GET/POST 都是 401，带凭据才行")
    void clientActuatorRequiresCredentials() {
        assertThat(status(ANONYMOUS, "http://localhost:" + clientPort + "/actuator/loggers")).isEqualTo(401);

        int post = ANONYMOUS.post().uri("http://localhost:" + clientPort + "/actuator/loggers/org.asura")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"configuredLevel\":\"DEBUG\"}")
                .exchange()
                .expectBody(String.class).returnResult().getStatus().value();
        assertThat(post).isEqualTo(401);
    }

    @Test
    @DisplayName("控制台带 CSRF token 真能改被监控端的日志级别——cookie 里的 token 直接放进请求头")
    void consoleCanChangeLogLevel() throws Exception {
        JsonNode instance = awaitRegisteredInstance();
        String id = instance.path("id").asText();

        String basic = "Basic " + Base64.getEncoder()
                .encodeToString((USERNAME + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));
        String base = "http://localhost:" + serverPort;

        // 1. 打开控制台首页，取浏览器会拿到的那个 cookie
        java.net.http.HttpResponse<String> page = CONSOLE.send(java.net.http.HttpRequest.newBuilder(URI.create(base + "/"))
                .header("Authorization", basic).GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(200);
        String cookie = page.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("XSRF-TOKEN="))
                .map(c -> c.substring(0, c.indexOf(';')))
                .findFirst()
                .orElseThrow(() -> new AssertionError("控制台首页没有下发 XSRF-TOKEN cookie，前端必然 403"));
        String token = cookie.substring("XSRF-TOKEN=".length());

        // 2. 按 SBA 前端的方式写：cookie 原值 -> X-XSRF-TOKEN 头
        java.net.http.HttpResponse<String> post = CONSOLE.send(java.net.http.HttpRequest.newBuilder(
                        URI.create(base + "/instances/" + id + "/actuator/loggers/org.asura"))
                .header("Authorization", basic)
                .header("Content-Type", "application/json")
                .header("Cookie", cookie)
                .header("X-XSRF-TOKEN", token)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"configuredLevel\":\"DEBUG\"}"))
                .build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(post.statusCode()).isEqualTo(204);

        // 3. 被监控端真的是 DEBUG 了，不是"接口返回成功但没生效"
        String loggers = asText(ADMIN, "http://localhost:" + clientPort + "/actuator/loggers/org.asura");
        assertThat(loggers).contains("DEBUG");
    }

    @Test
    @DisplayName("被监控端自己的业务接口可访问")
    void clientServesItsOwnApi() {
        String body = asText(ADMIN, "http://localhost:" + clientPort + "/api/hello/rock");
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

        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            // 不带 Accept: application/json 时 SBA 会返回控制台的 HTML，解析 JSON 直接报 Unexpected character '<'
            String body = ADMIN.get().uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange()
                    .expectBody(String.class).returnResult().getResponseBody();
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