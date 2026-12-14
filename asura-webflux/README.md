# asura-webflux

响应式 Web 服务端示例：一个机房温控的监控服务，演示 WebFlux 真正区别于 Spring MVC 的四个点——
**SSE 流式推送、每个订阅者独立的背压、并行聚合 + 超时降级、阻塞调用的正确归位**。

端口 `8130`。

## 1. 演示什么

| 能力 | 落地方式 | 看哪里 |
| --- | --- | --- |
| SSE 流式推送 | 控制器直接返回 `Flux<ServerSentEvent<...>>`，框架负责分帧和 flush | `StreamController#stream` |
| 多播 | 每机房一个 `Sinks.Many`，N 个客户端共享一份采样成本 | `ReadingStream#readings` |
| 每个订阅者独立背压 | `onBackpressureBuffer(bufferSize, 丢弃回调, DROP_LATEST)` | `ReadingStream#readings` |
| 丢弃可观测 | 丢弃数、订阅数、已结束数走 `/api/stats` | `StreamController#stats` |
| 并行聚合 | `Mono.zip(温度, 告警数)`，不依赖线程池大小 | `RoomAggregator#summarize` |
| 超时降级 | `zip` 之后统一 `timeout(200ms)`，超时返回 `source=DEGRADED` | 同上 |
| 阻塞调用隔离 | `Mono.fromCallable(...).subscribeOn(boundedElastic())` | `DiagnosisService#inspect` |

三个机房是刻意配成三种情况的，测试直接挑编号：

- `nj-1`：下游 30ms、基准 24.5℃、阈值 28℃ → 正常；
- `nj-2`：基准 27.8℃ > 阈值 26℃ → 常态过热，告警数 4；
- `sh-1`：下游 800ms > 超时 200ms → **必然走降级**，这条是让降级分支在测试里真被执行的关键。

## 2. 目录结构

```
asura-webflux
├── config/WebfluxProperties            采样间隔、缓冲大小、超时、流长度上限
├── domain/
│   ├── RoomProfile                     机房配置，sensorLatencyMillis 用来模拟慢下游
│   ├── SensorReading                   一次采样
│   ├── RoomSummary                     聚合结果，source 区分 LIVE / DEGRADED
│   └── Diagnosis                       阻塞调用的执行线程与耗时
├── service/
│   ├── RoomCatalog                     三个机房的静态配置
│   ├── ReadingStream                   多播热流 + 背压 + 生产循环
│   ├── RoomAggregator                  并行聚合 + 超时降级
│   └── DiagnosisService                阻塞调用挪到 boundedElastic
├── exception/RoomNotFoundException
└── web/
    ├── StreamController                SSE 流 + 运行时统计
    ├── RoomController                  机房列表、详情、聚合、诊断
    ├── ApiExceptionHandler             ProblemDetail 错误体
    └── dto/                            五个出参 record
```

`service` 层没有 interface + impl，也不需要：一个实现类、没有第二个实现、没有跨模块 SPI，加接口只是多一层跳转。

## 3. 启动

```bash
mvn -B -pl asura-webflux -am -DskipTests=true package
java -jar asura-webflux/target/asura-webflux-1.3.0-SNAPSHOT.jar
```

不需要 Docker、不需要中间件，纯内存 + 真 Netty。

## 4. 接口

```bash
# 机房列表（degradedExpected 提前告诉你哪个会降级）
curl -s localhost:8130/api/rooms

# 单个机房
curl -s localhost:8130/api/rooms/nj-1

# 聚合：快机房 LIVE
curl -s localhost:8130/api/rooms/nj-1/summary
# {"roomId":"nj-1","name":"南阳一号机房","celsius":24.5,"overheating":false,"alertCount":0,"source":"LIVE"}

# 聚合：慢机房 200ms 就返回 DEGRADED，不会等到 800ms
time curl -s localhost:8130/api/rooms/sh-1/summary
# {"roomId":"sh-1",...,"source":"DEGRADED"}   实际 0.243s

# 阻塞调用跑在哪个线程上
curl -s localhost:8130/api/rooms/nj-1/diagnose
# {"roomId":"nj-1","threadName":"boundedElastic-1","blockingMillis":30,"onEventLoop":false}

# SSE：推 3 条就收尾
curl -sN "localhost:8130/api/rooms/nj-1/stream?max=3"
# id:1796815365536
# event:reading
# data: {"roomId":"nj-1","celsius":25.7,"overheating":false,"atEpochMilli":1796815365536}
# ...

# 运行时统计
curl -s localhost:8130/api/stats
```

不传 `max` 时按 `default-max-events`（10）推完即止；传了也受 `max-events-limit`（100）封顶。

## 5. 关键写法

**SSE 不需要手管生命周期。** 返回 `Flux<ServerSentEvent<T>>` 就行，Spring 把每条元素写成一个 `event:` 帧，
客户端断开时自动取消订阅。用 `SseEmitter` 那套要自己持有一堆 emitter、自己删、自己判存活，在 WebFlux 里是倒退。

**多播用 `Sinks.Many`，不要用 `Flux.interval` 直接对外。** 直接返回 `Flux.interval(...)` 的后果是每个订阅者
各起一个定时器，10 个客户端就是 10 倍采样成本，而且它们的数据对不齐。`Sinks.many().multicast().directBestEffort()`
让生产者只有一个，订阅者共享结果。

**背压要落在"每个订阅者"上，而不是流本身。** 写法是：

```java
sink.asFlux()
    .onBackpressureBuffer(bufferSize, dropped -> this.dropped.incrementAndGet(), DROP_LATEST)
```

`onBackpressureBuffer` 会向上游无界请求、在自己这层缓冲，所以慢客户端只在自己这层丢数据，
不影响别人、也不会把内存撑爆。丢弃策略取 `DROP_LATEST`：监控流里最新一条比最老一条有价值。

**超时必须设在聚合之后、兜底之前。**

```java
Mono.zip(temperature, alerts)
    .map(pair -> RoomSummary.live(...))
    .timeout(Duration.ofMillis(200))
    .onErrorResume(TimeoutException.class, e -> Mono.just(RoomSummary.degraded(profile)));
```

逐个下游设超时要写很多遍，漏一个就等于没设。注意 `timeout` 抛的是 `java.util.concurrent.TimeoutException`
（不是 Reactor 自己的异常类），捕获类型写错的话 `onErrorResume` 不生效，异常会直接冒到调用方。

**降级结果要带来源。** `RoomSummary.source` 区分 `LIVE` / `DEGRADED`，降级时温度取基准值、告警数归零。
不带这个字段，调用方看到的"25℃"和真实 25℃ 无法区分——这是降级最常见的隐性事故。

**阻塞调用只有一种正确位置。**

```java
Mono.fromCallable(() -> jdbcQuery())            // 懒执行
    .subscribeOn(Schedulers.boundedElastic());   // 挪到弹性线程池
```

直接在返回 `Mono` 的方法体里调用 JDBC，阻塞的是 Netty 的 event loop 线程——一个线程扛着成百上千条连接，
堵住一个就堵住一片。`/diagnose` 把线程名返回出来，可以直接看到它跑在 `boundedElastic-*` 而不是
`reactor-http-nio-*`。

## 6. 实测踩过的坑

**① `Flux.onBackpressureBuffer(int, Consumer, BufferOverflowStrategy)` 的回调参数是被丢弃的元素。**
先写成 `dropped::incrementAndGet` 方法引用，编译直接报"无法将 `AtomicLong.incrementAndGet` 应用到
`SensorReading`"——参数签名是 `Consumer<? super T>`，不是 `Runnable`。要写成 `dropped -> this.dropped.incrementAndGet()`。

**② reactor-test 3.8 之后没有 `AssertSubscriber` 了。** 想手动控制请求量（测背压必需）得自己写：
`BaseSubscriber` 的 `request(long)` 是 `protected`，外部调不到，所以包一层 `RecordingSubscriber`
把"什么时候要、要几条"暴露出来。用 `StepVerifier` 做不到"只请求 1 条然后停住"。

**③ `take(n)` 结束时在上游表现为 cancel。** 每个 SSE 流取满 n 条后，`doOnCancel` 会被触发一次。
最初把 `/api/stats` 里的计数器叫 `canceled`，结果"正常取满"和"客户端断开"混在一起，从数字上分不开。
改成 `totalSubscriptions` / `closedSubscriptions` / `activeSubscribers` 三个数，语义才站得住——
服务端本来也无法区分这两种结束方式，不如别猜。

**④ 本地环回很难触发背压。** 用普通 `curl` 测不出丢弃：Netty 的写缓冲 + 客户端 recv 缓冲能吸收掉全部数据。
实测用 Python 建连接后**完全一个字节都不读**，把采样间隔压到 5ms、`max=20000`，5 秒内
`/api/stats` 的 `dropped` 从 0 涨到 14，客户端断开后 `activeSubscribers` 归 0。要复现丢弃必须让接收端真停住。

**⑤ `default-max-events` 不只是体验问题。** 最初不设上限，`curl` 永远不返回、集成测试没法结束。
设了之后又踩到"慢客户端测不出丢弃"——因为流在 10 条后就正常结束了，根本没积压。

**⑥ 不要在 WebFlux 模块里加 `asura-webmvc-deps`。** MVC 与 WebFlux 两套自动配置同时存在会打架，
本项目其它 `webmvc` 模块靠那个 pom 带 `starter-web`，`asura-webflux` 只能走 `starter-webflux`。

## 7. 测试

```bash
# 单元 65 条：不启 Spring、不连网络
mvn -B -pl asura-webflux -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成 9 条：真起 Netty（RANDOM_PORT），全部走真实 HTTP
mvn -B -pl asura-webflux -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **165/166 = 99.40%**（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。
唯一未覆盖的是 `ReadingStream` 第 79 行那句 `log.debug`，原因见本节末尾。

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `service/RoomAggregatorTest` | 8 | 快机房 LIVE、过热按超出阈值的度数算告警、慢机房降级、超时阈值真的生效、未知机房在订阅前就抛 |
| `service/ReadingStreamTest` | 6 | 多播到每个订阅者、机房之间互不串流、背压丢尾（20 条 / 缓冲 8 / 丢 12）、活跃订阅计数、停止时 complete、无订阅时 publish 不炸 |
| `service/ReadingStreamProducerTest` | 5 | `start()` 后每个机房都在推、采样值在基准 ±1.5 且一位小数、`stop()` 真的 dispose、重复 stop 幂等、停机后 publish 无害 |
| `service/DiagnosisServiceTest` | 4 | 阻塞调用跑在 `boundedElastic-*` 而不是 `reactor-http-nio-*`、耗时被 1000ms 截断、未知机房直接抛 |
| `service/RoomCatalogTest` | 5 | 三个机房的配置、`find` 空结果、`require` 抛 `RoomNotFoundException`、`all()` 排序 |
| `web/RoomControllerTest` | 7 | `degradedExpected` 由「机房下游耗时 vs 全局超时」算出、单机房详情、聚合结果与配置表名称合并、降级 source 不被改写成 LIVE、诊断映射 |
| `web/StreamControllerTest` | 6 | SSE 帧带 `id`/`event`、`max=0` 取默认 10、`max` 超限截到 100、正常 `max`、未知机房在订阅前拒掉、stats 计数 |
| `web/ApiExceptionHandlerTest` | 3 | 404 + `ROOM_NOT_FOUND`、400 + `INVALID_ARGUMENT`、两个码不同 |
| `web/dto/ResponseMappingTest` | 4 | 四个 DTO 的 `of` 逐字段对应（每个字段值互不相同，错位立刻暴露） |
| `config/WebfluxPropertiesTest` | 3 | 三个正数校验与 max-events 关系 |
| `domain/*Test` | 10 | 机房/采样/聚合结果三条记录的校验与降级判定 |
| `AsuraWebfluxApplicationTest` | 4 | 两个注解、构造器无副作用、`main` 委托 `SpringApplication.run` |

| 集成测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `StreamApiIT` | 9 | 真 HTTP 拉 SSE、默认与上限条数、未知机房 404、机房列表、LIVE 与 DEGRADED 两条摘要、诊断落在弹性线程、订阅计数归零 |

三个值得复用的手法：

- **不用 `Thread.sleep` 造慢**：`RoomAggregatorTest` 里的慢机房靠 `RoomProfile.sensorLatencyMillis` 直接配成
  800ms，超时配 200ms，`StepVerifier` 自然等到降级。把 timeout 删掉或用 10 秒，断言立刻红。
- **背压丢弃用"零请求"测**：`RecordingSubscriber(0)` 一条都不请求，推 20 条，断言 `dropped == 12`
  （缓冲 8 条，丢 12 条），再 `requestMore(1)` 断言拿到的是最早那条——证明丢的是尾巴不是开头。
- **IT 里把采样间隔压到 10ms**：`@SpringBootTest(properties = "asura.webflux.interval-millis=10")`，
  "默认推 10 条""上限 100 条"这类用例从十几秒降到一两秒。

补测时踩到的两个坑（写下来省得下次再踩）：

- **跨线程收集必须用 `CopyOnWriteArrayList`**。`start()` 的生产循环跑在 parallel 调度线程上，
  断言跑在测试线程上；用 `ArrayList` 会在"测试正在遍历、生产者正在 add"时抛
  `ConcurrentModificationException`——只跟时序有关，本机不复现、CI 上偶发。
  另外断言前先 `stop()`：数据还在变的时候，任何"条数/内容"的结论都不成立。
- **`ReadingStream:79` 的 `log.debug` 分支构造不出来**。sink 是
  `multicast().directBestEffort()`：没有订阅者时 `tryEmitNext` 返回 `FAIL_ZERO_SUBSCRIBER`
  （代码里显式排除了），而 `FAIL_OVERFLOW` / `FAIL_TERMINATED` / `FAIL_CANCELLED`
  这个 sink 类型产生不了——停机后再 publish 也仍然是 `FAIL_ZERO_SUBSCRIBER`
  （订阅者已被移除，判空优先）。要覆盖它只能反射塞一个 mock sink 进去，
  那样测的是 mock 的行为、不是这段代码的行为，所以留空并在此说明。

## 8. 上生产前要补的

- **采样源换成真实设备**：现在是 `Flux.interval` + 随机抖动，真实场景是每台设备的推送或定时拉取，还要处理设备离线。
  设备离线时应该推一条"心跳丢失"而不是静默，否则监控图看起来一切正常。
- **`Sinks` 没有重放**：`directBestEffort` 意味着新订阅者只能看到订阅之后的数据，刷新页面会丢一段历史。
  需要"进页面先补最近 N 条"时，得在 `ReadingStream` 前面挂一个有界历史缓冲，或者让前端先拉一次快照。
- **缺少鉴权与限流**：SSE 连接是长连接，一个恶意客户端可以挂几千条。生产上要在网关层限制每 IP 的并发连接数，
  并对 `max` 参数做更严格的控制。
- **丢弃数需要打点**：现在只在 `/api/stats` 里暴露累加值，生产上应该接 Micrometer，丢弃率突增是客户端跟不上的信号。
- **超时阈值要按机房配**：现在全局 200ms。真实环境里不同下游的基线差异很大，应该按机房/按下游分别配。
- **降级要能触发告警**：`source=DEGRADED` 现在只体现在响应体里，应该同时计数并在持续降级时报警，
  否则"一直在降级"和"一直正常"在监控大盘上看不出区别。
