package org.asura.test.container;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * RocketMQ 容器测试基类：一个 NameServer + 一个 Broker。
 *
 * <p>RocketMQ 没有官方的 Testcontainers 模块，也没有可用的嵌入式 broker，只能自己拼。
 * 两个容器挂在同一个自建网络上，broker 用服务名 {@code namesrv} 找到 NameServer。</p>
 *
 * <p>两个必须踩过的坑：</p>
 * <ol>
 *   <li><b>brokerIP1</b>：broker 默认把自己在容器内的 IP 注册到 NameServer，客户端拿着那个
 *       {@code 172.x.x.x} 根本连不上（宿主机到容器网络不通）。所以配置里写死
 *       {@code brokerIP1=127.0.0.1}，让客户端连宿主机的映射端口。</li>
 *   <li><b>端口必须固定</b>：既然注册的是 {@code 127.0.0.1:10911}，宿主机上的 10911 就必须真的
 *       映射到容器的 10911，不能用 Testcontainers 的随机端口。这里用
 *       {@code withCreateContainerCmdModifier} 显式绑定固定端口，代价是同一台机器上不能并行跑
 *       两套 RocketMQ 测试。</li>
 * </ol>
 *
 * <p>NameServer 端口不需要固定：客户端直接读 {@code getMappedPort}。</p>
 *
 * <p>容器启动比 redis/rabbitmq 慢（首次镜像约 370MB，broker 约 15~25 秒），因此是 JVM 级单例。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractRocketMqIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(AbstractRocketMqIntegrationTest.class);

    /** 与本地 docker 起的 broker 版本保持一致。 */
    public static final String ROCKETMQ_IMAGE = "apache/rocketmq:5.3.1";

    private static final int NAMESRV_PORT = 9876;
    private static final int BROKER_PORT = 10911;
    private static final int BROKER_HA_PORT = 10909;

    private static final String SUFFIX = Long.toString(System.nanoTime(), 36);

    /** 所有 *IT 共用的 topic，带随机后缀，避免反复跑读到上一次的位点。 */
    protected static final String TRACE_TOPIC = "asura-parcel-trace-it-" + SUFFIX;

    private static final RocketMqCluster CLUSTER = start();

    static {
        if (CLUSTER != null) {
            CLUSTER.createTopic(TRACE_TOPIC);
        }
    }

    @DynamicPropertySource
    static void rocketMqProperties(DynamicPropertyRegistry registry) {
        registry.add("asura.rocketmq.namesrv-addr", () -> ContainerSupport.valueOr(CLUSTER,
                () -> CLUSTER.namesrvAddr(), "127.0.0.1:" + NAMESRV_PORT));
        registry.add("asura.rocketmq.trace-topic", () -> TRACE_TOPIC);
    }

    /** broker 不可达时给测试一个明确的排查入口。 */
    protected static String namesrvAddr() {
        return ContainerSupport.valueOr(CLUSTER, () -> CLUSTER.namesrvAddr(), "127.0.0.1:" + NAMESRV_PORT);
    }

    private static RocketMqCluster start() {
        // 两个容器 + 一个 Network，启动写在 RocketMqCluster.start() 里，所以用 trySupply 而不是 tryStart
        return ContainerSupport.trySupply(RocketMqCluster::start, "RocketMQ 容器(" + ROCKETMQ_IMAGE + ")", log);
    }

    /** 容器与网络的生命周期跟着 JVM 走，不暴露给测试类。 */
    private static final class RocketMqCluster {

        private final Network network;
        private final GenericContainer<?> namesrv;
        private final GenericContainer<?> broker;

        private RocketMqCluster(Network network, GenericContainer<?> namesrv, GenericContainer<?> broker) {
            this.network = network;
            this.namesrv = namesrv;
            this.broker = broker;
        }

        static RocketMqCluster start() {
            Network network = Network.newNetwork();

            GenericContainer<?> namesrv = new GenericContainer<>(DockerImageName.parse(ROCKETMQ_IMAGE))
                    .withNetwork(network)
                    .withNetworkAliases("namesrv")
                    .withExposedPorts(NAMESRV_PORT)
                    .withCommand("sh", "mqnamesrv")
                    .waitingFor(Wait.forLogMessage(".*The Name Server boot success.*", 1)
                            .withStartupTimeout(Duration.ofMinutes(3)));
            namesrv.start();

            GenericContainer<?> broker = new FixedHostPortGenericContainer<>(ROCKETMQ_IMAGE)
                    .withFixedExposedPort(BROKER_PORT, BROKER_PORT)
                    .withFixedExposedPort(BROKER_HA_PORT, BROKER_HA_PORT)
                    .withNetwork(network)
                    .withCopyToContainer(Transferable.of(brokerConf()), "/home/rocketmq/broker.conf")
                    .withCommand("sh", "mqbroker", "-c", "/home/rocketmq/broker.conf")
                    .waitingFor(Wait.forLogMessage(".*boot success.*", 1)
                            .withStartupTimeout(Duration.ofMinutes(3)));
            broker.start();
            awaitBrokerRegistered(broker);

            return new RocketMqCluster(network, namesrv, broker);
        }

        /**
         * 等 broker 真的注册进 NameServer。
         *
         * <p>{@code boot success} 只说明 broker 进程起来了，它还要向 NameServer 注册才会出现在路由里。
         * 本地这两步的间隔通常不到 1 秒，一直没暴露出来；CI 的 runner 更慢，客户端拿着空路由去发送
         * 直接抛 {@code 发送轨迹失败}，在报告里表现成一堆跟断言毫无关系的 ERROR。</p>
         */
        private static void awaitBrokerRegistered(GenericContainer<?> broker) {
            long deadline = System.currentTimeMillis() + Duration.ofMinutes(2).toMillis();
            while (System.currentTimeMillis() < deadline) {
                try {
                    Container.ExecResult result = broker.execInContainer("sh", "mqadmin", "clusterList",
                            "-n", "namesrv:" + NAMESRV_PORT);
                    if (result.getExitCode() == 0 && result.getStdout().contains("broker-a")) {
                        log.info("RocketMQ broker 已注册进 NameServer");
                        return;
                    }
                } catch (java.io.IOException e) {
                    log.debug("查集群信息失败，一秒后重试", e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("等待 broker 注册被中断", e);
                }
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("等待 broker 注册被中断", e);
                }
            }
            throw new IllegalStateException("2 分钟内 broker 没有注册进 NameServer");
        }

        String namesrvAddr() {
            return "127.0.0.1:" + namesrv.getMappedPort(NAMESRV_PORT);
        }

        /**
         * 预先建 topic。不建也能发（broker 的 autoCreateTopicEnable），但消费者启动时拉不到路由，
         * 要等一个 rebalance 周期（约 20 秒）才开始消费，测试会凭空慢半分钟。
         */
        void createTopic(String topic) {
            try {
                Container.ExecResult result = broker.execInContainer("sh", "mqadmin", "updateTopic",
                        "-n", "namesrv:" + NAMESRV_PORT, "-c", "DefaultCluster",
                        "-t", topic, "-r", "4", "-w", "4");
                if (result.getExitCode() != 0) {
                    throw new IllegalStateException("建 topic 失败: " + result.getStderr());
                }
                log.info("RocketMQ 测试 topic 已创建: {}", topic);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("建 topic 被中断: " + topic, e);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("建 topic 失败: " + topic, e);
            }
        }

        private static String brokerConf() {
            return """
                    brokerClusterName=DefaultCluster
                    brokerName=broker-a
                    brokerId=0
                    deleteWhen=04
                    fileReservedTime=48
                    brokerRole=ASYNC_MASTER
                    flushDiskType=ASYNC_FLUSH
                    namesrvAddr=namesrv:%d
                    brokerIP1=127.0.0.1
                    autoCreateTopicEnable=true
                    autoCreateSubscriptionGroup=true
                    """.formatted(NAMESRV_PORT);
        }
    }
}