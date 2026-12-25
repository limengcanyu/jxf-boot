package org.asura.test.container;

import org.asura.test.Wait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.consul.ConsulContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Consul 容器测试基类。
 *
 * <p>用法：测试类继承本类并加 {@code @SpringBootTest}，
 * 容器地址会自动注入 {@code spring.cloud.consul.host/port}。</p>
 *
 * <p>Consul 必须用 {@code agent -dev} 启动，否则容器里没有 agent，8500 端口不接受 HTTP 请求。
 * 容器同样是 JVM 级单例，故意不加 {@code @Container}（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractConsulIntegrationTest {

    public static final int CONSUL_PORT = 8500;

    private static final Logger log = LoggerFactory.getLogger(AbstractConsulIntegrationTest.class);

    /** 复用同一个客户端：每个请求 new 一个 HttpClient 会各自建连接池且用完不关，连接会一路堆到 Consul 限流。 */
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final ConsulContainer CONSUL = startContainer();

    static {
        if (CONSUL != null) {
            // 必须用系统属性，不能用 @DynamicPropertySource：
            // spring.config.import 在 EnvironmentPostProcessor 阶段解析，而 @DynamicPropertySource
            // 是通过 ApplicationContextInitializer 注入的，时机更晚，ConsulConfigDataLocationResolver
            // 看不到它——表现是 "config data resource ... cannot be found"，看起来像 KV 里没数据。
            // 系统属性优先级高于 application.yml，是这个阶段唯一可靠的入口。
            System.setProperty("spring.cloud.consul.host", CONSUL.getHost());
            System.setProperty("spring.cloud.consul.port", String.valueOf(CONSUL.getMappedPort(CONSUL_PORT)));
            // 服务注册到 Consul 的地址：必须是"Consul 容器能回连到的宿主地址"。
            // 不写这条，Spring Cloud Consul 会探测本机网卡得到 192.168.x.x 并把健康检查 URL 写成
            // http://192.168.x.x:<port>/actuator/health/readiness——macOS/Windows 的 Docker Desktop 里
            // 容器访问宿主局域网 IP 是不通的（实测 curl 直接 000），健康检查永远 critical，
            // readiness 一直 DOWN，表现是"注册成功但发现不到实例"。生产环境注册真实 IP/hostname，不用这条。
            System.setProperty("spring.cloud.consul.discovery.hostname", "host.docker.internal");
        }
    }

    private static ConsulContainer startContainer() {
        // 不要再调 withConsulCommand("agent -dev ...")：ConsulContainer 默认已经带
        // agent -dev -client 0.0.0.0，重复追加会在容器里起第二个 agent，
        // 报 "Failed to start RPC layer: listen tcp 127.0.0.1:8300: bind: address already in use".
        return ContainerSupport.tryStart(
                () -> new ConsulContainer(DockerImageName.parse("hashicorp/consul:1.20"))
                        // Docker Desktop（macOS/Windows）自带 host.docker.internal，Linux 上默认没有，
                        // 必须显式映射到宿主网关。缺了它 Consul 容器回连健康检查地址时会 DNS 失败，
                        // 表现是"注册成功、健康检查永远 critical"——GitHub runner 就是这么红的。
                        .withExtraHost("host.docker.internal", "host-gateway"),
                "Consul 容器(hashicorp/consul:1.20)", log);
    }

    protected static boolean isDockerAvailable() {
        return CONSUL != null;
    }

    /**
     * @return 宿主机上的 Consul HTTP 地址，形如 {@code http://localhost:32768}，供测试直接读写 KV
     */
    protected static String consulHttpUrl() {
        return "http://" + CONSUL.getHost() + ":" + CONSUL.getMappedPort(CONSUL_PORT);
    }

    @DynamicPropertySource
    static void consulProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.consul.host",
                () -> ContainerSupport.valueOr(CONSUL, () -> CONSUL.getHost(), "127.0.0.1"));
        registry.add("spring.cloud.consul.port", () -> ContainerSupport.valueOr(CONSUL,
                () -> String.valueOf(CONSUL.getMappedPort(CONSUL_PORT)), String.valueOf(CONSUL_PORT)));
    }

    /**
     * 冻结 Consul 进程（{@code docker pause}），模拟"注册中心抖动/不可达"。
     *
     * <p>为什么用 pause 而不是 {@code stop()} + {@code start()}：dev 模式的 Consul 把数据放在内存里，
     * 重启后 Raft index 从头开始，而客户端 ConfigWatch 记着的是重启前的 index；服务端 index 比客户端小时，
     * 变更会被当成"过期响应"忽略——之后改 KV 不再自动刷新，看起来像"热更新彻底坏了"。
     * pause 只是冻结进程，内存与 index 都不动，恢复后长轮询立刻接上。</p>
     *
     * <p>使用方必须 {@code try/finally} 配 {@link #resumeConsul()}，否则整个测试类的后续用例都在等超时。</p>
     */
    protected static void pauseConsul() {
        if (CONSUL == null) {
            return;
        }
        CONSUL.getDockerClient().pauseContainerCmd(CONSUL.getContainerId()).exec();
    }

    /**
     * 解冻 Consul，并等到 HTTP 端口真的能应答再返回（pause 刚解除时连接仍会被拒）。
     */
    protected static void resumeConsul() {
        if (CONSUL == null) {
            return;
        }
        CONSUL.getDockerClient().unpauseContainerCmd(CONSUL.getContainerId()).exec();
        Wait.until(() -> {
            try {
                HttpResponse<String> response = HTTP
                        .send(HttpRequest.newBuilder(URI.create(consulHttpUrl() + "/v1/status/leader"))
                                        .timeout(Duration.ofSeconds(2)).GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                return response.statusCode() == 200;
            } catch (IOException e) {
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }, Duration.ofSeconds(30), "Consul 解冻后 30 秒内仍未恢复应答");
    }
}