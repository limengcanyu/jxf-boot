# asura-test

测试基座。给各模块的 `*IT` 提供两样东西：**Testcontainers 容器基类**（不用本机装 Redis/PostgreSQL/MongoDB…）
和一个**轮询等待工具**（不用 `Thread.sleep` 等异步结果）。

它不是示例模块，没有业务代码、也不打可执行 jar，以 `test` scope 被十几个模块引入。

## 1. 这个模块解决什么

集成测试最容易烂在三个地方，这里对每个都给了固定答案：

1. **环境依赖**：测试要求本机装着 Redis、MySQL、Kafka，换台机器就跑不了。→ 容器基类把"要什么中间件"压进代码。
2. **等异步结果**：消息消费、缓存失效这类断言天然滞后，于是到处 `Thread.sleep(2000)`——慢了不一定过、快了就红。
   → `Wait.until(...)` 轮询到条件成立，超时给明确文案。
3. **容器生命周期**：每个测试类各起一份容器，跑一轮测试十分钟；或者容器停了上下文还指着它，报 `Connection reset`。
   → 容器是 **JVM 级单例**，整个测试 JVM 共用一份。

## 2. 目录结构

```
asura-test/src/main/java/org/asura/test/
├── Wait.java                                轮询等待
└── container/
    ├── ContainerSupport.java                     两段公共逻辑：软失败启动、地址回落
    ├── AbstractRedisIntegrationTest.java          redis:7-alpine
    ├── AbstractPostgresIntegrationTest.java       postgres:16-alpine
    ├── AbstractMySQLIntegrationTest.java          mysql:8.4
    ├── AbstractMongoIntegrationTest.java          mongo:7（单节点副本集）
    ├── AbstractMySQLMongoIntegrationTest.java     mysql:8.4 + mongo:7 副本集（跨库事务用）
    ├── AbstractElasticsearchIntegrationTest.java  elasticsearch:9.2.0（单节点、关安全）
    ├── AbstractRabbitIntegrationTest.java         rabbitmq:4-management
    ├── AbstractPulsarIntegrationTest.java         apachepulsar/pulsar:3.3.2
    ├── AbstractRocketMqIntegrationTest.java       apache/rocketmq:5.3.1（namesrv + broker 两容器）
    └── AbstractConsulIntegrationTest.java         hashicorp/consul:1.20
```

## 3. 怎么用

引入依赖（`test` scope）：

```xml
<dependency>
    <groupId>io.github.jiangxingfeng</groupId>
    <artifactId>asura-test</artifactId>
    <version>${project.version}</version>
    <scope>test</scope>
</dependency>
```

然后继承基类、加 `@SpringBootTest`，**不要**自己写容器：

```java
@SpringBootTest
class OrderCacheIT extends AbstractRedisIntegrationTest {

    @Autowired OrderCacheService cache;

    @Test
    void cachedOrderExpires() {
        Wait.until(() -> cache.get("order-1") == null, Duration.ofSeconds(5), "缓存没有被清掉");
    }
}
```

## 4. 每个基类注入什么

| 基类 | 镜像 | 注入的属性 |
|---|---|---|
| `AbstractRedisIntegrationTest` | `redis:7-alpine` | `spring.data.redis.host` / `.port` |
| `AbstractPostgresIntegrationTest` | `postgres:18-alpine` | `spring.datasource.url` / `.username` / `.password` / `.driver-class-name`（库 `asura_test`，账号 `asura/asura`） |
| `AbstractMySQLIntegrationTest` | `mysql:8.4` | `spring.datasource.url` / `.username` / `.password`（库 `asura_test`，账号 `asura/asura`） |
| `AbstractMongoIntegrationTest` | `mongo:7` | `spring.mongodb.uri`（副本集，库 `asura_test`） |
| `AbstractMySQLMongoIntegrationTest` | 上面两个 | 两个都注入；给跨 MySQL/MongoDB 事务的模块用 |
| `AbstractElasticsearchIntegrationTest` | `elasticsearch:9.2.0` | `spring.elasticsearch.uris`（单节点、`xpack.security` 关闭、`-Xms512m`） |
| `AbstractRabbitIntegrationTest` | `rabbitmq:4-management` | `spring.rabbitmq.host` / `.port` / `.username` / `.password` |
| `AbstractPulsarIntegrationTest` | `apachepulsar/pulsar:3.3.2` | `spring.pulsar.client.service-url` / `spring.pulsar.admin.service-url`，另有 `httpServiceUrl()` 给排查用 |
| `AbstractRocketMqIntegrationTest` | `apache/rocketmq:5.3.1` | `asura.rocketmq.namesrv-addr` / `asura.rocketmq.trace-topic`，另有 `namesrvAddr()` |
| `AbstractConsulIntegrationTest` | `hashicorp/consul:1.20` | `spring.cloud.consul.host` / `.port`，另有 `consulHttpUrl()` 供直接读写 KV。**用 `System.setProperty` 注入**：`spring.config.import` 在 `EnvironmentPostProcessor` 阶段解析，`@DynamicPropertySource` 太晚看不到。暂停/恢复用 `pauseConsul()` / `resumeConsul()`（`docker pause`，不是 `stop`+`start`——dev 模式重启会让 Raft index 回退，客户端的 ConfigWatch 从此忽略所有更新） |

Kafka 是唯一的例外：`asura-kafka` 用 `spring-kafka-test` 的 `@EmbeddedKafka`（进程内 KRaft），不走容器。
理由写在那个模块的 IT 里——Kafka 的嵌入式 broker 启动比容器快、且不占 Docker 资源，没必要统一。

## 5. 两个关键设计

**容器用静态字段手动 `start()`，不加 `@Container`。**
`@Container` 的语义是"每个测试类前启动、类结束就停"。而 Spring 的 `ApplicationContext` 是**按配置缓存的**：
第二个测试类即使拿到新容器，也可能复用第一个类建好的老上下文（里面存着旧端口），于是报 `Connection reset`。
写成静态字段 + 手动 start，整个 JVM 只有一份容器，上下文缓存也不会指向死掉的端口。
容器由 Testcontainers 的 Ryuk 在 JVM 退出时回收，不需要写 `@AfterAll` 手动停。

**`@Testcontainers(disabledWithoutDocker = true)` + 启动失败返回 null。**
没有 Docker 的环境（CI 跑纯单元测试、同事本地）应该是**跳过**而不是失败——一个业务用例的失败要能说明业务坏了，
不能是因为没装 Docker。所以基类的 `startContainer()` 内部 catch 住异常、记一条 `log.error`，让属性退化到本地默认端口；
正常情况下扩展会先跳过整个类。**日志不能省**：有 Docker 但镜像拉不下来时，测试会悄悄连本地端口，
外部只看到一堆 `Connection refused`，没有那行日志就查不到真实原因。

**超时后再补查一次是故意的。** 循环每 50ms 检查一轮，退出前那一刻可能刚好错过条件成立，
所以超时之后无条件再查一次——减少"其实成了却报超时"的误判。真正超时的情况依然会抛，文案里带毫秒数与自定义信息。

## 6. 实测踩过的坑

**1. Redis 基类原来静默吞异常。** 另外六个基类都有 `log.error("xxx 容器启动失败，测试将连接本地 ...")`，
只有 Redis 那个 `catch` 是空的。本地没 Redis 时表现为 `Unable to connect to Redis`，看不出"其实容器没起来"。
已补齐日志。

**2. RocketMQ 的 topic 必须带随机后缀。** `TRACE_TOPIC` 用 `System.nanoTime()` 的 36 进制拼后缀。
反复跑同一个 topic 会读到上一次的消费位点，表现为"第一次跑通过、第二次跑一条消息都没消费到"。

**3. 容器名只给最后的 DNS 名。** RocketMQ broker 的 `broker.conf` 里要写 namesrv 地址，
用 `docker run --name rocketmq-namesrv` 起的容器，只有 `rocketmq-namesrv` 这个名字能被解析；
如果 broker 里写的是别的别名（比如 `namesrv`），必须显式 `--network-alias`，否则 broker 启动日志报连不上 namesrv、
容器却一直是 running，从外面完全看不出问题。

**4. 别用 `withCreateContainerCmdModifier` 改 HostConfig。** 想映射固定端口时 `new HostConfig()` 会把
Testcontainers 已经配好的网络一起覆盖掉，容器起来了但不在预期网络里，两边互相看不见。

**5. 缺 JDBC driver 时容器"起不来"却不报错。** `JdbcDatabaseContainer` 的启动探测走
`DriverManager` + `getJdbcUrl()`，classpath 里没有 driver 就抛 `NoDriverFoundException`；
本项目只有 `testcontainers-mysql`（不含 driver），`ContainerSupport.tryStart` 把异常吞掉返回 null，
表现是"MySQL 基类永远连本地 3306"。已在 pom 里补 `test` scope 的 `mysql-connector-j` 与 `org.postgresql:postgresql`。
**使用方模块自带的 driver 不能算数**——基类自己的 IT 要在自己的 classpath 上跑得起来。

**6. 静态字段不参与继承。** `AbstractMySQLMongoIntegrationTest` 里没有 `MYSQL` 字段，它声明在父类
`AbstractMySQLIntegrationTest` 上，`getDeclaredField("MYSQL")` 在子类上直接 `NoSuchFieldException`。
反射取静态字段必须沿 `getSuperclass()` 往上找，并且要触发的是**声明类**的静态初始化（容器在它的 `<clinit>` 里起）。

**7. Consul 端口映射出来 ≠ API 可用。** 容器 ready 之后 agent 还要选一次 leader，立刻发 HTTP 会 `Connection refused`。
探测必须轮询（30 秒内每 500ms 打一次 `/v1/status/leader`），不能一次性判死。

## 7. 测试

```bash
mvn -B -pl asura-test test                              # 单元测试 20 条，不需要 Docker
mvn -B -pl asura-test verify -Pintegration               # 集成测试 9 条，Testcontainers 起 MySQL
mvn -B -pl asura-test verify -Pintegration              # + ContainerBaseStartupIT 9 条，真起 11 类容器，约 100 秒
```

三层分工，谁也不替代谁：

| 层 | 条数 | 需要 Docker | 守什么 |
|---|---|---|---|
| `WaitTest` / `ContainerSupportTest` / `ContainerBaseContractTest` | 20 | 否 | 逻辑与写法约定 |
| `ContainerBaseStartupIT` | 9 | 是 | 每个基类在真 Docker 上到底能不能起来、地址注入对不对 |

`WaitTest` 5 条：条件已成立立刻返回、真在轮询而不是查一次、超时抛 `AssertionError` 且消息含毫秒数与自定义文案、
线程被中断时抛 `IllegalStateException` 而不是死循环、零超时也要先查一次（`Duration.ZERO` 时循环体不执行，
靠循环外那次兜底检查救回来）。

`ContainerSupportTest` 8 条：`tryStart` 起得来就返回且只 start 一次、`start()` 抛异常时返回 null
（不抛给测试类，否则 `disabledWithoutDocker` 来不及跳过）、构造失败/工厂返回 null 同样走兜底、
`trySupply` 不负责 start（多容器场景）、`valueOr` 容器缺失时**连 lambda 都不调**（否则就是
`REDIS.getHost()` 立刻 NPE）。

`ContainerBaseContractTest` 7 条：**不启动任何容器**，只扫 `target/classes` 与 `src/main/java` 查约定。
扫到 11 个基类、`@Testcontainers(disabledWithoutDocker = true)` 全在、字段没有 `@Container`、
容器是静态单例（RocketMQ 那种"两个容器封进内部类"也算）、每个基类都有静态 `@DynamicPropertySource`
（Consul 例外，走系统属性）、容器启动必须走 `ContainerSupport.tryStart/trySupply`、
基类里不许再出现 `catch (RuntimeException` 与 `容器 == null ? 本地 : 容器地址`、
不许注册 Boot 4 已改名的 `spring.data.mongodb` / Boot 2 时代的 `spring.redis` 前缀。

`ContainerBaseStartupIT` 9 条（集成，需要 Docker）：**11 个基类逐个真起一遍**，每条验证四件事——
字段非 null、`isRunning()`、`getMappedPort(...) > 0`、`@DynamicPropertySource` 注册的 key 与取值指向容器——
验完立刻 `stop()`，所以峰值只占一个容器；`@TestMethodOrder(OrderAnnotation)` 保证串行。
RocketMQ 那条不 stop（`RocketMqCluster` 是没有关闭入口的私有内部类，交 Ryuk 回收），改为断言 namesrv 可解析、
topic 带随机后缀。

**这条 IT 专门防"软失败吃掉真失败"**：`tryStart` 把异常吞掉返回 null 时，所有继承方的 IT 只会"跳过"，
`mvn verify` 依旧全绿，而实际上再也没人连到真数据库。本轮就靠它抓到两个真实缺陷，见 §6 的 5、6 条。

### 覆盖率怎么算：两个口径，别混着看

| 口径 | 命令 | 行 | 分支 | 方法 | 类 |
|---|---|---|---|---|---|
| 只跑单元 | `verify -Pcoverage` | 23/258 = **8.9%** | 8/40 | 6/123 | 2/14 |
| 单元 + IT | `-Pintegration -Pcoverage verify` | 193/258 = **74.8%** | 22/40 | 87/123 | **14/14 = 100%** |

只跑单元时分子只有 `Wait` 与 `ContainerSupport`，分母却是 11 个基类的静态启动块——**这个 8.9% 是口径产物，
不是待办**。要交代基类自身，跑第二个口径：类 14/14 全覆盖，剩下的 65 行集中在三类地方，都是刻意留白：

- 软失败分支（`tryStart` 返回 null 之后的回落、`awaitAmqp` 的超时/中断/容器中途退出、
  `pauseConsul`/`resumeConsul` 在 Docker 不可用时的早返回）；
- RocketMQ `start()` 里建 Network、写 `broker.conf`、拼 `RocketMqCluster` 的那段（起得来就走不到异常侧）；
- 各基类的 `private 构造器` 与常量行。

真要覆盖它们只能"造一个起不来的容器"，那是在测 Testcontainers 自己，收益为零。

## 8. 上生产前要补的

- **镜像版本靠自觉对齐**。基类里写死了 `redis:7-alpine`、`postgres:18-alpine`、`mysql:8.4`、
  `mongo:7`、`neo4j:5.26`、`hashicorp/consul:1.20`、`rabbitmq:4-management`、`apachepulsar/pulsar:3.3.2`、
  `apache/rocketmq:5.3.1`、`elasticsearch:9.2.0`，和 `docker-compose`、部署环境是两处维护，容易漂。
  真要防漂，把镜像名提到父 POM 的 `properties` 里统一引用。
- **全仓已无 H2**。原来用 `jdbc:h2:mem` 冒充 MySQL 的模块（`asura-mybatis-plus-*`、`asura-ddd-structure`、
  `asura-modulith-structure` 等）已全部换成 Testcontainers 起真实库，基类复用本模块的
  `AbstractMySQLIntegrationTest`。H2 的 MySQL 兼容模式验不了 `ON DUPLICATE KEY UPDATE`、字符集、锁行为。
- **容器是串行共享的**。`mvn -T` 并行构建时，多个模块若同时继承同一个基类，会在各自的 JVM 里各起一份容器——
  共享只在同一个 JVM 内成立。当前仓库不用 `-T`，暂不冲突。