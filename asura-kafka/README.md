# asura-kafka

Kafka 的生产级用法：声明式建 topic、可靠发送（`acks=all` + 幂等）、JSON 序列化、
手动提交位移、重试与死信、Kafka Streams 聚合（可选开启）。

## 1. 目录结构

```
org.asura.kafka
├── AsuraKafkaApplication        # 只启动；@ConfigurationPropertiesScan
├── config
│   ├── KafkaTopic               # topic 名的唯一出处，代码里不写字符串字面量
│   ├── AsuraKafkaProperties     # asura.kafka.*，目前只有 send-timeout
│   ├── KafkaTopicConfig         # 用 TopicBuilder 声明三个 topic
│   ├── KafkaErrorHandlingConfig # 重试 + 死信（DeadLetterPublishingRecoverer）
│   └── KafkaStreamsConfig       # 开关控制，默认关闭
├── domain/OrderEvent            # record
├── service
│   ├── OrderEventPublisher      # 同步等发送结果，失败抛异常
│   └── exception                # OrderEventPublishException
├── support/EventTracker         # 内存记录已处理与死信，供接口与测试断言
├── listener                     # OrderEventListener / DeadLetterListener
├── streams/OrderStatsTopology   # 静态 apply(StreamsBuilder)，便于单测
└── web                          # OrderEventController + dto + ProblemDetail 异常处理
```

原 `asura-kafka-streams` 模块只有一个 `KafkaStreamsConfig` 加一个空测试，已并入本模块的
`streams` 包，仓库少一个模块（80 → 79）。

## 2. 启动

```bash
docker run -d --name asura-kafka -p 9092:9092 apache/kafka:4.4.0
mvn -pl asura-kafka -am spring-boot:run
```

端口 8096，broker 地址走 `KAFKA_BOOTSTRAP_SERVERS`（默认 `127.0.0.1:9092`）。

三个 topic 由 `KafkaTopicConfig` 在启动时声明：`asura.order.events`（3 分区）、
`asura.order.events-dlt`（1 分区）、`asura.order.stats`（1 分区）。不用手工建。

## 3. 接口

| 场景 | 命令 |
| :--- | :--- |
| 发订单事件 | `curl -X POST localhost:8096/api/order-events -H 'Content-Type: application/json' -d '{"orderId":"order-1","itemName":"机械键盘","quantity":2,"amount":599.00}'` |
| 查已处理事件 | `curl localhost:8096/api/order-events` |
| 查死信 | `curl localhost:8096/api/order-events/dead-letters` |

`quantity` 传 `0` 或负数会被消费者抛出并转投死信，用来验证失败链路。

## 4. 容易踩的坑

**Boot 4 里 Kafka 自动配置被拆成了独立模块。** 只引 `spring-kafka` 不会带来
`KafkaTemplate`、`@KafkaListener` 的处理基础设施，`spring.kafka.*` 全部不生效，而且启动不报错——
症状是"监听器根本不工作"。必须显式加 `org.springframework.boot:spring-boot-kafka`。
（mongodb、flyway 在 Boot 4 有同款拆分坑。）

**死信后缀是 `-dlt`，不是 `.DLT`。** spring-kafka 4.x 的 `DeadLetterPublishingRecoverer`
默认把 `<topic>-dlt` 当死信目标。常量里写 `asura.order.events.DLT` 时，broker 会自动建
`asura.order.events-dlt` 并把消息投进去，而监听器盯的是另一个 topic——表现为"死信凭空消失"。
topic 名统一放 `KafkaTopic` 里，别在两处各写一遍。

**死信里的失败原因 header 是 `KafkaHeaders.DLT_EXCEPTION_MESSAGE`。** 转投时 header 会被加
`kafka_dlt-` 前缀，写 `KafkaHeaders.EXCEPTION_MESSAGE` 永远拿到 null，排查时看不到任何线索。

**消费失败别 try-catch 吞掉。** 吞了就等于"处理失败但提交位移"，消息直接丢。
本模块让异常抛出去，交给 `DefaultErrorHandler`：`IllegalArgumentException` 不重试、
其余异常退避 500ms 重试 2 次，仍失败则转投死信，并 `setCommitRecovered(true)` 保证位移推进。

**发送必须等结果。** 只 `send()` 不看 future，broker 不可用、topic 无权限都会静默失败。
`OrderEventPublisher` 用 `future.get(sendTimeout)`，超时/失败/中断分别抛异常给上层。

**`ack-mode: record` 与"处理成功才提交"是两件事。** 记录级提交解决的是批内部分成功的问题；
真正的语义还取决于异常是否抛出。两者要一起用才不掉消息。

**别把消息头塞满类型信息。** 默认 JsonSerializer 会写 `__TypeId__` 全类名，跨语言消费方读不懂；
本模块关掉 `spring.json.add.type.headers`，消费端用 `spring.json.value.default.type` 显式指定类型，
同时把 `spring.json.trusted.packages` 写成 `org.asura.kafka.domain`（精确包名）。

**Kafka Streams 会把应用变成常驻进程。** `@EnableKafkaStreams` 会拉起一组 Streams 线程且必须有
`application-id`，本地/CI 里会拖慢启动、还会在 broker 上留 consumer group。所以用
`asura.kafka.streams.enabled=false` 默认关掉，只想看示例时才打开。

**集成测试要等分区分配完成再发消息。** 容器是上下文刷新后才开始消费的，发早了消息会卡在
分配前的空窗里，用例 30s 超时、单跑又能过——本模块就踩了这个偶发失败。
用 `ContainerTestUtils.waitForAssignment(container, 分区数)` 在 `@BeforeEach` 里等分配完。

## 5. 测试

```bash
mvn -pl asura-kafka -am test                    # 单元测试，不需要 Docker
mvn -pl asura-kafka -am verify -Pintegration    # 集成测试，嵌入式 broker
```

2 条单元测试 + 2 条集成测试：

- `OrderStatsTopologyTest`（2）：用 `TopologyTestDriver` 直接喂数据，按商品累计件数；`itemName` 为空归 `unknown`
- `OrderEventFlowIT`（2）：正常事件被消费；非法事件重试后进死信且不算处理成功

Kafka 的集成测试**没有**继承 `asura-test` 里的 `AbstractKafkaIntegrationTest`（也不存在这个类），
用的是 `@EmbeddedKafka` 的进程内 KRaft broker：不依赖 Docker，比 Testcontainers 快，是
`TESTING.md` 里"中间件一律 Testcontainers"的已知例外。

## 6. 上生产前请自查

- **`min.insync.replicas` 与 `acks=all` 配套**：单副本集群上 `acks=all` 没有意义，生产至少 3 副本 + `min.insync.replicas=2`。
- **消费者要幂等**：Kafka 是至少一次语义，重复投递一定会发生。按业务主键做去重（Redis `SET NX EX` 或唯一约束），别指望"不会重复"。
- **死信要有人看**：接监控（死信 topic 堆积、消费 lag、重试次数），否则 DLT 就是黑洞。本模块只在死信监听里打日志。
- **`EventTracker` 是内存版**，只用于演示与测试，重启即失效，多实例间也不共享。
- **分区数定了很难改**：扩容分区会打乱 key 到分区的映射，同 key 顺序性只保证在单分区内。`asura.order.events` 定为 3 分区，是演示用，生产按吞吐评估。
- **key 不要留空**：本模块用 `orderId` 做 key，保证同一订单进同一分区、按序处理；key 为 null 会轮询分区，顺序性丢失。
- **Streams 的 `application-id` 上线前固定**，改了会从零重建状态；同时注意本地状态目录与 rebalance 行为。