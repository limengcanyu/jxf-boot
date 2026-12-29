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
│   ├── KafkaErrorHandlingConfig # 重试 + 死信（DeadLetterPublishingRecoverer）+ 死信专用容器工厂
│   └── KafkaStreamsConfig       # 开关控制，默认关闭
├── domain/OrderEvent            # record
├── service
│   ├── OrderEventPublisher      # 同步等发送结果，失败抛异常
│   └── EventTracker             # 内存记录已处理与死信，供接口与测试断言
├── exception/OrderEventPublishException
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

出错统一返回 `application/problem+json`（RFC 9457），每条都带 `type=about:blank` 与 `instance`：

| 情况 | 状态码 | `title` |
| :--- | :--- | :--- |
| 消息没写进 Kafka（broker 不可达 / 确认超时） | 503 | 消息投递失败（可重试） |
| 字段校验失败（`itemName` 空、`quantity` < 1） | 400 | 参数校验失败（带 `errors` 映射） |
| 请求体读不懂（坏 JSON / `quantity:"abc"` / 空 body） | 400 | 请求体无法解析 |
| 参数类型不对 / 缺必填参数 | 400 | 参数类型不匹配 / 缺少必需参数 |
| 路径不存在 | 404 | 接口不存在 |
| 方法写错（`PUT /api/order-events`） | 405 | 请求方法不支持（带 `supported`） |
| `Content-Type` 不是 JSON | 415 | 请求体类型不支持（带 `supported`） |
| `Accept` 只要 XML | 406 | 无法产出客户端要求的格式（带 `producible`） |
| 其他未知异常 | 500 | 服务器内部错误（detail 固定「请稍后重试」，堆栈只进日志） |

三条硬约定（改代码时别破）：

1. **必写 `@Order(HIGHEST_PRECEDENCE)`**。Boot 自带的 `ProblemDetailsExceptionHandler` 也是
   `@ControllerAdvice`，不写 `@Order` 时字段级提示一条都跑不到。
2. **错误响应必须显式写 `application/problem+json`**。不写的话错误体自己要再过内容协商，
   `Accept: application/xml` 打 4xx 就是空 body。
3. **每个可能出现的 4xx 都要显式接住**。没接住的会落到容器 `/error`，回来的既不是 problem+json
   也不是中文；`application.yml` 里因此显式写死 `server.error.include-stacktrace: never`。

## 4. 容易踩的坑

**Spring Kafka 的 JSON 有两代，`JsonSerializer` 是 Jackson 2 那一代。** 4.x 同时提供了
`JacksonJsonSerializer` / `JacksonJsonDeserializer` / `JacksonJsonSerde`（内部 `tools.jackson` 的 `JsonMapper`），
`spring.json.*` 的配置键完全一样。本模块用的是 Jackson 3 那几个——用老的 `JsonSerializer` 会在同一个进程里
再造一套 JSON 默认值（`FAIL_ON_UNKNOWN_PROPERTIES`、`java.time` 格式都跟 HTTP 层不一致），
而且必须为它显式依赖 `com.fasterxml.jackson.core:jackson-databind`。换掉之后 pom 里那条 Jackson 2 依赖已删除。
这类改动功能测试测不出来（报文形状、offset 全都一样），`OrderEventFlowIT.kafkaJsonStackIsJackson3` 专门断言"跑的是哪个类"。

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

**没被 advice 接住的 4xx 会落到容器 `/error`，形状和内容都不可控。** 本模块的 415 以前就是这样：
body 变成 `{timestamp,status,error,trace,message,path}`，与其它错误两套形状；本机实测还带着**完整堆栈**
（`org.springframework...` 一路到 `Thread.run`），内部类名直接回给客户端。补上 415/406 两个处理器后
这条路径根本不进 `/error`，另外在 `application.yml` 里显式写了 `server.error.include-stacktrace: never`
兜底——防的是"哪天又漏接一条异常"。

**消费失败别 try-catch 吞掉。** 吞了就等于"处理失败但提交位移"，消息直接丢。
本模块让异常抛出去，交给 `DefaultErrorHandler`：`IllegalArgumentException` 不重试、
其余异常退避 500ms 重试 2 次，仍失败则转投死信，并 `setCommitRecovered(true)` 保证位移推进。

**一条读不懂的消息能把整个分区卡死——而且现成的错误处理器救不了你。**
`JsonDeserializer` 反序列化失败是在 `poll()` 阶段抛 `RecordDeserializationException`，异常根本没进监听器，
`DefaultErrorHandler` 不参与；容器对它的处理是 seek 回原 offset 重试，于是同一条 offset 无限刷日志，
**后面排队的好消息永远轮不到**（本机实测：一条 `{"orderId":` 之后，partition 0 彻底不再前进）。
解法是 consumer 的 `value-deserializer` 换 `ErrorHandlingDeserializer` + 配
`spring.deserializer.value.delegate.class`：它把失败包成 `DeserializationException` 当消息体往下传，
错误处理器才接得住，`addNotRetryableExceptions(DeserializationException.class)` 后直接进死信、位移推进。

**死信 topic 上的 payload 是 `byte[]`，用 JSON 序列化器发出去会变成 base64。**
`DeadLetterPublishingRecoverer` 在"反序列化失败"这条路径上拿到的是原始字节；如果转投用的模板是
`JsonSerializer`，它会把 `byte[]` 编成 `"IntcIm9yZGVySWRcIjoi"`——**死信里只剩一串看不懂的字符，
而"能看到原始报文"恰恰是死信存在的理由**。所以 `kafkaErrorHandler` 按 payload 类型注册了两个模板：
`byte[].class` 走 `ByteArraySerializer`（原样写入），其余走正常 JSON。实测死信记录里能直接看到 `{"orderId":`。

**死信消费者绝不能继续用 `JsonDeserializer`。** 坏报文在死信 topic 上会再炸一次，
又被 `DeadLetterPublishingRecoverer` 转投到 `asura.order.events-dlt-dlt`，一层层加后缀变成死信风暴。
本模块给它单独的 `dltContainerFactory`：`StringDeserializer` 双向 + `AckMode.RECORD` +
`FixedBackOff(0, 0)` 的错误处理器（只记日志、`setCommitRecovered(true)`、不转投）。
另外要把主消费者的 `spring.deserializer.*` / `spring.json.*` 从 props 里剔掉，否则 delegate 配置会把 DLT 也带偏。

**发送必须等结果。** 只 `send()` 不看 future，broker 不可用、topic 无权限都会静默失败。
`OrderEventPublisher` 用 `future.get(sendTimeout)`，超时/失败/中断分别抛异常给上层。

**`send()` 还会同步抛异常，不只是返回失败的 future。** broker 不可达时它先阻塞取元数据（默认
`max.block.ms=60s`），然后直接抛 `org.springframework.kafka.KafkaException: Send failed`。
只 catch `TimeoutException`/`ExecutionException` 接不住它，表现为"请求挂一分钟、回 500"。
本模块把 `max.block.ms` 压到与 `asura.kafka.send-timeout` 一致的 5s，并把这个异常也转成
`OrderEventPublishException`（→503），实测 broker 停掉时 5.1s 返回 503。

**别用一个 `@ExceptionHandler(Exception.class)` 收口所有错误。** 那会把空 body、坏 JSON、
`quantity:"abc"`、路径写错全抬成 500，调用方拿"改参数就能成功"的请求去无限重试，日志里也分不清谁的错。
出口按"调用方该怎么办"分：503 可重试、400 改请求、404/405 改 URL 或方法、只有 500 才是服务自身故障。
并且 `@RestControllerAdvice` 必须写 `@Order(Ordered.HIGHEST_PRECEDENCE)`——不写就是最低优先级，
Boot 自带的 `ProblemDetailsExceptionHandler` 会先把这些异常接走，字段级提示一条都跑不到。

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

**Jackson 3 把 `FAIL_ON_UNKNOWN_PROPERTIES` 的默认值改成了关，拼错字段会静默吞掉。**
`POST {"itemNam":"键盘","quantity":1,"amount":9.9}` 原来回 **202**，落一条 `itemName=null` 的事件，
消费端再抛 NPE 进死信——错误离现场已经很远。现在 yml 里显式
`spring.jackson.deserialization.fail-on-unknown-properties: true`，Jackson 抛
`UnrecognizedPropertyException`，`ApiExceptionHandler` 把它翻成
`400 {"title":"请求体无法解析","field":"itemNam","detail":"请求体包含未知字段：itemNam，请检查字段拼写"}`。
两个细节：①只影响 HTTP 层的 ObjectMapper，Kafka 的 `JsonDeserializer` 有自己的 mapper，不受影响；
②字段名是**按类名 + 反射**取的（`UnrecognizedPropertyException` 在 Jackson 2 是
`com.fasterxml.jackson.databind.exc`、Jackson 3 是 `tools.jackson.databind.exc`，同名但类型不兼容），
硬 import 一个就把模块钉死在某条升级路径上。

**standalone 的 MockMvc 复现不了这条。** `MockMvcBuilders.standaloneSetup` 没有 Boot 的
`spring.jackson.*` 配置、也没有给 `ProblemDetail` 注册 mixin：前者导致不显式给转换器打开开关就测不到 400，
后者导致 `field`/`errors` 这些自定义属性落在 `properties` 下面而不是平铺。所以"字段名被点名"这条
只能在 `@SpringBootTest(RANDOM_PORT)` 的真端口上验。

## 5. 测试

```bash
mvn -pl asura-kafka -am test                    # 单元测试，不需要 Docker
mvn -pl asura-kafka -am verify -Pintegration    # 集成测试，嵌入式 broker
```

80 条单元测试 + 15 条集成测试，单测 **行 / 分支 / 指令 / 方法 全 100%**（223 行、66 分支、1100 指令）：

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `config/KafkaErrorHandlingConfigTest` | 8 | 死信转投器、500ms×2 退避、`commitRecovered`、`IllegalArgumentException`/`DeserializationException` 不重试、重试监听器日志、按 payload 类型选模板（`byte[]` 不走 JSON）、死信容器（`StringDeserializer` + `AckMode.RECORD` + 不重试不转投 + 剔掉 `spring.deserializer.*`/`spring.json.*`，其余配置（`bootstrap.servers`）必须留着）、死信 handler 自己也失败时只记日志并提交位移（真调一次 `handleOne`，断言返回「已处理」且日志带 topic/partition/offset） |
| `config/KafkaTopicConfigTest` | 3 | 三个 topic 的名字/分区数/副本数，死信名与 `-dlt` 后缀一致 |
| `service/EventTrackerTest` | 5 | 按 orderId 去重、死信不去重、`clear()` 两个表都清、读出快照不可变、空表返回空列表 |
| `web/OrderEventControllerTest` | 7 | POST 202、orderId 缺省补 UUID、校验 400、投递失败 503、两个 GET、已处理列表原样透传（不是恒空列表） |
| `web/ApiExceptionHandlerTest` | 34 | 信封三件套（problem+json / `about:blank` / `instance`）；503 投递失败；400 字段校验（`errors` 映射、只有全局错误时退回全局消息）；400 请求体三类文案（语法错、类型错、缺 body，均砍 `at [Source:` 且不回控制器签名）；404（`NoResourceFound` + `NoHandlerFound`）；405 带/不带 `supported`；415 带 `supported`；406 带 `producible`；`?page=abc`；缺必填参数；500 不漏内部文本；`ErrorResponse` 保留状态码且英文标题汉化；另三条走 MVC：类型不匹配与空 body 都是 400、拼错字段名 400 且 detail 点名；分支补足：字段错误无 message 退回「不合法」、415 无 Content-Type 写「未知类型」、ErrorResponse 自带中文标题不被覆盖、非标准状态码 999 保留原 body、无请求上下文不写 instance、JSON 提前结束、`cause` 自引用不死循环、类名匹配但取不到 `getPropertyName` 时退回通用文案、真跑 Jackson 解析出来的未知字段要同时改 detail 并平铺 `field` 属性、消息本身就以 ` at [Source` 开头时不许砍成空串 |
| `listener/OrderEventListenerTest` | 6 | 正常入账、`quantity<=0` 抛业务异常、`tracker` 只记成功、死信监听 reason 兜底 `unknown` |
| `service/OrderEventPublisherTest` | 6 | 以 orderId 为 key 发送、超时/写入失败/中断三种失败都转 `OrderEventPublishException`；`send()` 同步抛 `KafkaException`（有无 cause）同样转换，不抛 NPE |
| `config/KafkaStreamsConfigTest` | 1 | `orderStatsStream` 真把拓扑挂进 `StreamsBuilder` |
| `streams/OrderStatsTopologyTest` | 5 | `TopologyTestDriver` 直接喂数据，按商品累计件数；`itemName` 为 null 或空白归 `unknown`；值为 `null` 的记录被跳过（不在 key mapper 里 NPE）；`quantity<=0` 不计入（含「0 件换了商品名会凭空建 0 件分组」那条） |
| `exception/OrderEventPublishExceptionTest` | 2 | 两个构造器（带/不带 cause） |
| `AsuraKafkaApplicationTest` | 3 | 注解齐全、构造器无副作用、`main` 原样委托 |

集成测试：

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `listener/OrderEventFlowIT` | 5 | 正常事件被消费；非法事件重试后进死信且不算处理成功；读不懂的报文也进死信且 payload 是**原文**（不是 base64）；坏报文之后同一分区的好消息照样被消费（分区没被卡死）；JSON 编解码跑在 Jackson 3 的 `JacksonJson*` 上（不是 Jackson 2 的 `Json*`） |
| `web/ApiErrorSemanticsIT` | 10 | 真端口（`RANDOM_PORT`）上的错误语义：缺字段 400、类型不匹配 400、空 body 400、未知路径 404（含 `Accept: text/html`）、错误方法 405（含 `Accept: application/xml`）、415 且 **body 里不能有堆栈**、406 **body 非空**、**拼错字段名 400 且 `field` 平铺在顶层**、正常下单 202 且被消费；每条都断言 problem+json + 中文标题 + `type` + `instance` |

配置类这几条是"配错也不报错、只是消息静默丢失"的地方，所以不写成"拿到非 null 的 Bean"：
`DefaultErrorHandler` 的内部状态不是公开 API，用 `ReflectionTestUtils` 取出 `failureTracker`
再断言 `recoverer` 是 `DeadLetterPublishingRecoverer`、`backOff` 是 `FixedBackOff(500, 2)`、
`commitRecovered=true`；"不重试"用 `removeClassification(IllegalArgumentException.class)` 返回
`FALSE` 来验证（登记进去的值本身就是"可重试 = false"），再顺手断言没登记过的异常是 `null`，
防止有人把所有异常一棍子打成不重试。重试监听器是个 lambda，不真调一次
`failedDelivery(record, ex, 2)` 就永远覆盖不到——而现在 `warn` 里的位移与次数是排查死信的唯一线索。
死信的 `DefaultErrorHandler` 同理：它的 recoverer 就是"记日志 + 跳过"，只有死信自己也失败时才执行，
不真调一次 `handleOne` 就永远走不到。这一条顺带钉住了"死信的死信"——返回值必须是「已处理」
（偏移照常提交），日志必须带 topic/partition/offset，否则出事后找不到是哪条。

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