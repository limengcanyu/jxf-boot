package org.asura.test.container;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 冒烟：11 个基类在真实 Docker 上**每一个都能把容器拉起来、并把地址注入 Environment**。
 *
 * <p>为什么这一条值得花几分钟起十来个容器：基类的启动走的是
 * {@link ContainerSupport#tryStart} 的软失败——失败返回 {@code null}、只留一条 error 日志，
 * 测试类交给 {@code @Testcontainers(disabledWithoutDocker = true)} 跳过。
 * 于是"镜像 tag 被删了""waitingFor 永远不满足""属性 key 拼错"这三种故障，
 * 表现都是<strong>IT 全绿</strong>，只是再也没有人连到真数据库/真 broker。
 * 各模块自己的 IT 发现不了，因为它跳过的理由看起来跟"这台机器没装 Docker"一模一样。
 *
 * <p>与 {@link ContainerBaseContractTest} 的分工：那个用反射守写法约定（不加 {@code @Container}、
 * 走 {@code ContainerSupport}、不写已改名的属性前缀），一个容器都不起；这个只守"真能起、真能注入"。
 *
 * <p><b>内存</b>：容器是 JVM 级单例，十一条一次全起会占 5GB 上下。所以每条验证完立刻
 * {@code stop()}，峰值只有最贵的那个。{@code stop()} 只影响本 JVM，各模块自己的 IT 在别的 JVM 里。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContainerBaseStartupIT {

    /**
     * 探针用的 HTTP 客户端：一次 IT 里要发十几次请求（轮询 leader、pause 后等超时），
     * 每个方法各建一个就是十几个独立连接池。提到字段上，随 JVM 复用。
     */
    private static final HttpClient PROBE_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).build();

    @BeforeAll
    static void requireDocker() {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "没有 Docker，跳过");
    }

    @Test
    @Order(1)
    @DisplayName("MySQL + MongoDB 组合基类：两个容器都起来，两个前缀都注入（组合基类没别的验证入口）")
    void mysqlMongoCombinationStarts() throws Exception {
        // 组合基类自己不造容器：初始化它会连带拉起父类的 MySQL，mongo() 再拉起 MongoDB
        initialized(AbstractMySQLMongoIntegrationTest.class);

        Map<String, Supplier<Object>> injected = inject(AbstractMySQLMongoIntegrationTest.class, "mongoProperties");
        assertThat(injected).containsOnlyKeys("spring.mongodb.uri");
        assertThat(injected.get("spring.mongodb.uri").get().toString())
                .as("组合基类的 mongodb.uri 是本地回落值，说明 MongoDB 容器没起来")
                .startsWith("mongodb://")
                .contains(String.valueOf(mappedPort(AbstractMongoIntegrationTest.class, "MONGO", 27017)));

        // 父类的数据源注入：容器在、key 拼错时 Spring 会去连本地 3306
        Map<String, Supplier<Object>> datasource = inject(AbstractMySQLIntegrationTest.class, "mysqlProperties");
        assertThat(datasource).containsKeys(
                "spring.datasource.url", "spring.datasource.username", "spring.datasource.password");
        assertThat(datasource.get("spring.datasource.url").get().toString())
                .as("组合基类的数据源是本地回落值，说明 MySQL 容器没起来")
                .startsWith("jdbc:mysql://")
                .contains(String.valueOf(mappedPort(AbstractMySQLIntegrationTest.class, "MYSQL", 3306)));
        assertThat(datasource.get("spring.datasource.username").get()).isEqualTo("asura");

        // 单独的 Mongo 基类注入：组合基类只覆盖它自己那个 mongoProperties
        Map<String, Supplier<Object>> mongo = inject(AbstractMongoIntegrationTest.class, "mongoProperties");
        assertThat(mongo.get("spring.mongodb.uri").get().toString()).contains("/asura_test");

        stop(AbstractMongoIntegrationTest.class, "MONGO");
        stop(AbstractMySQLIntegrationTest.class, "MYSQL");
    }

    @Test
    @Order(2)
    @DisplayName("Redis 基类：容器起来、6379 映射、spring.data.redis.* 指向容器")
    void redisStarts() throws Exception {
        Class<?> owner = initialized(AbstractRedisIntegrationTest.class);

        assertRunning(owner, "REDIS", AbstractRedisIntegrationTest.REDIS_PORT);
        Map<String, Supplier<Object>> injected = inject(owner, "redisProperties");
        assertThat(injected.get("spring.data.redis.host").get())
                .isEqualTo(container(owner, "REDIS").getHost());
        assertThat(injected.get("spring.data.redis.port").get().toString())
                .isEqualTo(String.valueOf(mappedPort(owner, "REDIS", AbstractRedisIntegrationTest.REDIS_PORT)));

        stop(owner, "REDIS");
    }

    @Test
    @Order(3)
    @DisplayName("PostgreSQL 基类：jdbc:postgresql 指向容器，driver 固定写成 org.postgresql.Driver")
    void postgresStarts() throws Exception {
        Class<?> owner = initialized(AbstractPostgresIntegrationTest.class);

        assertRunning(owner, "POSTGRES", 5432);
        Map<String, Supplier<Object>> injected = inject(owner, "datasourceProperties");
        assertThat(injected.get("spring.datasource.url").get().toString())
                .startsWith("jdbc:postgresql://")
                .contains("/asura_test")
                .contains(String.valueOf(mappedPort(owner, "POSTGRES", 5432)));
        assertThat(injected.get("spring.datasource.driver-class-name").get()).isEqualTo("org.postgresql.Driver");
        assertThat(injected.get("spring.datasource.username").get()).isEqualTo("asura");

        stop(owner, "POSTGRES");
    }

    @Test
    @Order(4)
    @DisplayName("RabbitMQ 基类：5672 映射、账号取容器生成的 admin")
    void rabbitStarts() throws Exception {
        Class<?> owner = initialized(AbstractRabbitIntegrationTest.class);

        assertRunning(owner, "RABBIT", 5672);
        Map<String, Supplier<Object>> injected = inject(owner, "rabbitProperties");
        assertThat(injected.get("spring.rabbitmq.port").get().toString())
                .isEqualTo(String.valueOf(mappedPort(owner, "RABBIT", 5672)));
        assertThat(injected.get("spring.rabbitmq.username").get()).isEqualTo("guest");

        stop(owner, "RABBIT");
    }

    @Test
    @Order(5)
    @DisplayName("Consul 基类：走系统属性而不是 @DynamicPropertySource（config.import 要更早看到）")
    void consulStarts() throws Exception {
        Class<?> owner = initialized(AbstractConsulIntegrationTest.class);

        assertRunning(owner, "CONSUL", AbstractConsulIntegrationTest.CONSUL_PORT);
        // 这条是 Consul 唯一的价值点：属性必须在 EnvironmentPostProcessor 阶段就可见
        assertThat(System.getProperty("spring.cloud.consul.host"))
                .as("Consul 没写系统属性：config.import 阶段看不到，会报 config data resource cannot be found")
                .isEqualTo(container(owner, "CONSUL").getHost());
        assertThat(System.getProperty("spring.cloud.consul.port"))
                .isEqualTo(String.valueOf(mappedPort(owner, "CONSUL", AbstractConsulIntegrationTest.CONSUL_PORT)));

        // 真发一次 HTTP：端口映射出来了但 agent 没起（漏了 agent -dev）时，端口通、接口不通。
        // 容器 ready 后 agent 还要选一次 leader，所以必须轮询，不能用一次性请求判死。
        HttpResponse<String> response = null;
        IOException lastFailure = null;
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            try {
                response = PROBE_CLIENT.send(
                        HttpRequest.newBuilder(URI.create(
                                        AbstractConsulIntegrationTest.consulHttpUrl() + "/v1/status/leader"))
                                .timeout(Duration.ofSeconds(5)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    break;
                }
            } catch (IOException e) {
                lastFailure = e;
            }
            Thread.sleep(500L);
        }
        assertThat(response).as("Consul HTTP 30s 内没起来：%s", lastFailure).isNotNull();
        assertThat(response.statusCode()).as("Consul HTTP 不通").isEqualTo(200);

        // 冻结/解冻是使用方模拟"注册中心抖动"的入口，自己也得能跑通。
        // pause 后进程被冻住：TCP 连得上但永远不应答，所以断言超时而不是连接被拒。
        AbstractConsulIntegrationTest.pauseConsul();
        try {
            assertThatThrownBy(() -> PROBE_CLIENT.send(
                    HttpRequest.newBuilder(URI.create(
                                    AbstractConsulIntegrationTest.consulHttpUrl() + "/v1/status/leader"))
                            .timeout(Duration.ofSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()))
                    .as("pause 后请求必须在 2 秒内超时，否则 pauseConsul 没生效")
                    .isInstanceOf(HttpTimeoutException.class);
        } finally {
            AbstractConsulIntegrationTest.resumeConsul();
        }
        assertThat(PROBE_CLIENT.send(
                HttpRequest.newBuilder(URI.create(AbstractConsulIntegrationTest.consulHttpUrl() + "/v1/status/leader"))
                        .timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode())
                .as("resumeConsul 返回时 Consul 必须已经能应答，否则调用方紧接着的请求会假失败")
                .isEqualTo(200);

        stop(owner, "CONSUL");
    }

    @Test
    @Order(6)
    @DisplayName("Neo4j 基类：bolt 7687 映射、认证账号密码注入")
    void neo4jStarts() throws Exception {
        Class<?> owner = initialized(AbstractNeo4jIntegrationTest.class);

        assertRunning(owner, "NEO4J", AbstractNeo4jIntegrationTest.BOLT_PORT);
        Map<String, Supplier<Object>> injected = inject(owner, "neo4jProperties");
        assertThat(injected.get("spring.neo4j.uri").get().toString())
                .startsWith("bolt://")
                .endsWith(String.valueOf(mappedPort(owner, "NEO4J", AbstractNeo4jIntegrationTest.BOLT_PORT)));
        assertThat(injected.get("spring.neo4j.authentication.username").get()).isEqualTo("neo4j");
        assertThat(injected.get("spring.neo4j.authentication.password").get()).isEqualTo("asura-neo4j");

        stop(owner, "NEO4J");
    }

    @Test
    @Order(7)
    @DisplayName("Elasticsearch 基类：9200 映射、uris 带 http:// 前缀（少了它客户端直接拒绝）")
    void elasticsearchStarts() throws Exception {
        Class<?> owner = initialized(AbstractElasticsearchIntegrationTest.class);

        assertRunning(owner, "ELASTIC", 9200);
        Map<String, Supplier<Object>> injected = inject(owner, "elasticsearchProperties");
        assertThat(injected.get("spring.elasticsearch.uris").get().toString())
                .startsWith("http://")
                .endsWith(String.valueOf(mappedPort(owner, "ELASTIC", 9200)));

        stop(owner, "ELASTIC");
    }

    @Test
    @Order(8)
    @DisplayName("Pulsar 基类：6650 映射，service-url 指向容器")
    void pulsarStarts() throws Exception {
        Class<?> owner = initialized(AbstractPulsarIntegrationTest.class);

        assertRunning(owner, "PULSAR", 6650);
        Map<String, Supplier<Object>> injected = inject(owner, "pulsarProperties");
        assertThat(injected.get("spring.pulsar.client.service-url").get().toString())
                .isEqualTo("pulsar://" + container(owner, "PULSAR").getHost() + ":"
                        + mappedPort(owner, "PULSAR", 6650));

        stop(owner, "PULSAR");
    }

    @Test
    @Order(9)
    @DisplayName("RocketMQ 基类：两个容器拼起来、namesrv 可解析、topic 带随机后缀")
    void rocketMqStarts() throws Exception {
        String namesrv = AbstractRocketMqIntegrationTest.namesrvAddr();

        // 回落值是 127.0.0.1:9876；真起来了 CLUSTER 非 null、端口是随机映射
        assertThat(field(AbstractRocketMqIntegrationTest.class, "CLUSTER"))
                .as("RocketMQ 集群为 null：两个容器没起来，测试会连本地 9876")
                .isNotNull();
        assertThat(namesrv).startsWith("127.0.0.1:").isNotEqualTo("127.0.0.1:9876");
        assertThat(AbstractRocketMqIntegrationTest.TRACE_TOPIC).contains("asura-parcel-trace-it-");

        // 这条不 stop：两个容器挂在自建网络上，内部类没暴露关闭入口，交给 Ryuk 在 JVM 退出时回收
    }

    // ---------------------------------------------------------------- 反射工具

    /** 触碰 Class 触发静态初始化 —— 容器在静态块里启动。 */
    private static Class<?> initialized(Class<?> type) throws ClassNotFoundException {
        return Class.forName(type.getName(), true, type.getClassLoader());
    }

    private static GenericContainer<?> container(Class<?> owner, String fieldName) throws Exception {
        return (GenericContainer<?>) field(owner, fieldName);
    }

    /**
     * 沿继承链找字段：静态字段不参与继承，组合基类（如 AbstractMySQLMongoIntegrationTest）
     * 上的 MYSQL 实际声明在父类 AbstractMySQLIntegrationTest 里，getDeclaredField 在子类上找不到。
     */
    private static Object field(Class<?> owner, String fieldName) throws Exception {
        for (Class<?> type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(fieldName);
                initialized(type);
                field.setAccessible(true);
                return field.get(null);
            } catch (NoSuchFieldException ignored) {
                // 继续往父类找
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + fieldName);
    }

    private static int mappedPort(Class<?> owner, String fieldName, int containerPort) throws Exception {
        return container(owner, fieldName).getMappedPort(containerPort);
    }

    private static void assertRunning(Class<?> owner, String fieldName, int containerPort) throws Exception {
        GenericContainer<?> container = container(owner, fieldName);
        assertThat(container)
                .as("%s.%s 为 null：启动失败被 ContainerSupport 兜底吞掉了", owner.getSimpleName(), fieldName)
                .isNotNull();
        assertThat(container.isRunning()).as("%s 起来了又退出了", container.getDockerImageName()).isTrue();
        assertThat(container.getMappedPort(containerPort))
                .as("%s 的端口 %d 没映射：容器没真起来", container.getDockerImageName(), containerPort)
                .isPositive();
    }

    private static void stop(Class<?> owner, String fieldName) throws Exception {
        container(owner, fieldName).stop();
    }

    /**
     * 直接调基类的 {@code @DynamicPropertySource} 方法，把它注册的属性收进 Map。
     *
     * <p>不启 Spring 上下文：这一层要验的是"注册了哪些 key、取值指向谁"。起一个 ApplicationContext
     * 会把 11 个基类的属性解析混在一起，失败时看不出是哪个基类错了。
     */
    private static Map<String, Supplier<Object>> inject(Class<?> owner, String methodName) throws Exception {
        Method method = null;
        for (Class<?> current = owner; current != null && current != Object.class; current = current.getSuperclass()) {
            try {
                method = current.getDeclaredMethod(methodName, DynamicPropertyRegistry.class);
                break;
            } catch (NoSuchMethodException ignored) {
                // 继续往父类找：mysqlProperties 声明在 AbstractMySQLIntegrationTest 上
            }
        }
        assertThat(method).as("%s 及其父类都找不到 %s", owner.getSimpleName(), methodName).isNotNull();
        method.setAccessible(true);
        Recorder recorder = new Recorder();
        method.invoke(null, recorder);
        return recorder.values;
    }

    private static final class Recorder implements DynamicPropertyRegistry {

        private final Map<String, Supplier<Object>> values = new LinkedHashMap<>();

        @Override
        public void add(String name, Supplier<Object> valueSupplier) {
            values.put(name, valueSupplier);
        }
    }
}