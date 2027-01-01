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
java -jar asura-webflux/target/asura-webflux-1.6.11-SNAPSHOT.jar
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

# 运行时统计（producerAlive / productionFailures / publishFailures 是"服务活着但不再出数据"的三个信号）
curl -s localhost:8130/api/stats
# {"activeSubscribers":0,"totalSubscriptions":3,"closedSubscriptions":3,"dropped":0,
#  "bufferSize":8,"producerAlive":true,"productionFailures":0,"publishFailures":0}
```

`max` 的三条规则：**不传** → 按 `default-max-events`（10）推完即止；**传了就必须是正整数**，
`?max=0` / `?max=-3` 一律 400 + `INVALID_ARGUMENT`；**超过 `max-events-limit`（100）** 按 100 截断。
实际生效条数写在响应头 `X-Max-Events` 里：`?max=999999` 时客户端看到 `X-Max-Events: 100` 才知道
"是推完了，不是被砍在半路"——流正常结束和被截断在事件体上长得一模一样。

```bash
curl -s "localhost:8130/api/rooms/nj-1/stream?max=0"
# {"detail":"max 必须是正整数，实际 0","status":400,"title":"请求参数不合法","code":"INVALID_ARGUMENT"}
```

参数用 `Integer` 接而不是 `int + defaultValue = "0"`，就是为了分清"没传"和"传了 0"：
后者会让明确要 0 条的客户端收到 10 条，联调时几乎查不出来。

配置项 `asura.webflux.downstream-timeout-millis` 有上限 **3_600_000（1 小时）**：
再大的值等价于"没有超时"，属于配置错误，启动即失败，而不是留一个永不触发的超时。

### 错误响应

所有错误都是 `application/problem+json` 同一套信封：`status` 给人看、`code` 给程序分支、
`detail` 写中文原因。**没有** `timestamp` / `path` / `error` 这套默认体。

| 场景 | 状态码 | `code` | `detail` |
| --- | --- | --- | --- |
| 机房不存在 | 404 | `ROOM_NOT_FOUND` | `机房不存在: xx-9` |
| 路径不存在 | 404 | `NOT_FOUND` | `资源不存在：/api/nope` |
| 方法不支持 | 405 | `METHOD_NOT_ALLOWED` | `请求方法不支持：PUT，该路径支持：GET` |
| 内容类型不支持 | 415 | `UNSUPPORTED_MEDIA_TYPE` | `不支持的请求内容类型：text/plain，只接受：application/json, ...` |
| Accept 满足不了 | 406 | `NOT_ACCEPTABLE` | `无法按 Accept 指定的类型返回，该接口只产出：text/event-stream` |
| 参数类型错 | 400 | `INVALID_ARGUMENT` | `参数 max 的取值不合法：abc，需要 Integer`（附 `parameter`、`rejectedValue`） |
| 业务校验不过 | 400 | `INVALID_ARGUMENT` | `max 必须是正整数，实际 0` |
| 请求体读不出来 | 400 | `INVALID_BODY` | `请求体不合法：无法按 Content-Type 解析，...` |

这些框架 4xx 在 WebFlux 里是 `NoResourceFoundException` / `MethodNotAllowedException` /
`UnsupportedMediaTypeStatusException` / `NotAcceptableStatusException` / `ServerWebInputException`，
和 MVC 的同名状态不是同一批类，`ResponseEntityExceptionHandler` 的覆写方法在这里一个都对不上。
本模块没有消费请求体的接口，**415 走不到**，但 handler 里仍然接住——它是通用形状的一部分。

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

**采样循环必须自己接住异常，否则一次抖动就永久停摆。** `Flux.interval(...).subscribe(tick -> ...)`
用的是 `LambdaSubscriber`：`tick` 里抛出的任何 `RuntimeException` 都会让它**取消整条 interval 订阅**。
结果就是服务仍然 200、actuator 仍然 UP、`/api/stats` 照样有响应，只是再也没有新读数——监控图停在某个点，
而所有健康检查都是绿的。正确写法是每轮独立 try/catch（一轮失败不影响下一轮），并且**把失败次数暴露出来**：

```java
.subscribe(tick -> tick(), this::onProducerError);   // interval 自身出错才走第二个参数，至少留 ERROR 日志
// tick() 内部：catalog.all().forEach(...); 出错 productionFailures.incrementAndGet()
```

`/api/stats` 里加了 `producerAlive` 与 `productionFailures` 两个字段。没有它们，"静默停摆"和"一切正常"
在外部看起来完全一样。

**"还活着"必须进健康检查，否则 K8s 不会重启它。** `/api/stats` 有了 `producerAlive` 只是"能看见"，
探针看的却是 `/actuator/health`——采样循环死后它依旧是 `UP`，Pod 永远不会被重启，监控图就一直停在那个点。
本模块用一个 `HealthIndicator` 把 `producerAlive` 接进健康检查：

```java
@Component("readingStreamHealth")   // 注意别叫 "readingStream"
class ReadingStreamHealthIndicator implements HealthIndicator {
    public Health health() {
        return stream.producerAlive()
                ? Health.up().withDetail("activeSubscribers", ...).build()
                : Health.down().withDetail("productionFailures", ...).build();
    }
}
```

`dropped` / `publishFailures` / `productionFailures` 只作为 detail 暴露、不参与 UP/DOWN 判定：
慢客户端丢包是 `onBackpressureBuffer` 的设计内行为，让它把整个实例判死会变成"客户端越慢，Pod 被重启得越勤"。
Boot 4 里这套接口在 `org.springframework.boot.health.contributor` 包（不是 Boot 3 的 `actuate.health`）。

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

**⑦ SSE 响应头里没有 `Cache-Control`，中间层就敢把帧攒起来。** 改前实测只有
`Content-Type: text/event-stream;charset=UTF-8` 与 `transfer-encoding: chunked`。
SSE 的一帧只有几十字节：中间的缓存/企业代理会按默认策略缓存这个 200 响应，客户端拿到一份旧流；
Nginx 默认 `proxy_buffering on`，攒够 buffer 才下发，表现是"连上了、几十秒没有一条数据，然后一次来一串"。
两个头就够：`Cache-Control: no-cache` + `X-Accel-Buffering: no`（后者是 Nginx 认的开关，不必改 nginx.conf）。
`asura-sse` 的 `SseEmitter` 端点同样漏了这两个头，一起补上。

**⑥ `?max=abc` 回的是没有 `code` 的 ProblemDetail。** 参数类型不对抛 `ServerWebInputException`，
WebFlux 默认按 RFC 9457 回 400，但 body 里只有 `type/title/status/detail`。本模块的错误体约定是
"`status` 给人看、`code` 给程序分支"，少了 `code` 客户端就落到"未知错误"分支。
最初只补到「回 `INVALID_ARGUMENT` + 一句『请求参数无法解析』」——调用方知道有参数不对，
但不知道是哪个、填了什么。现在按原因链分流：有 `TypeMismatchException` / `NumberFormatException`
才回「参数 max 的取值不合法：abc，需要 Integer」并附 `parameter`/`rejectedValue`，
两者都没有（真·请求体读不出来）才回 `INVALID_BODY`。

**⑨ 框架 4xx 是另一批类，不接就落回 Boot 默认体。** 补完 `ServerWebInputException` 之后，
`GET /api/nope`、`PUT /api/rooms/nj-1/summary`、`Accept: application/xml` 仍然回
`{timestamp,path,status,error}`（`error` 是英文 `Not Found`）。WebFlux 的框架 4xx
（`NoResourceFoundException`、`MethodNotAllowedException`、`UnsupportedMediaTypeStatusException`、
`NotAcceptableStatusException`）和 MVC 不是同一批类，`ResponseEntityExceptionHandler` 的覆写方法
一个都对不上，只能逐类 `@ExceptionHandler` 接住，并且必须写 `@Order(HIGHEST_PRECEDENCE)`——
容器里的 `WebFluxResponseStatusExceptionHandler` 否则会抢先处理。

**⑦ `LambdaSubscriber` 会把 tick 里的异常变成"取消订阅"。** 见第 5 节"采样循环必须自己接住异常"。

**⑧ `management.endpoint.health.show-details: always` 会向匿名请求吐组件明细。** 本模块原来就写着 `always`，
`/actuator/health` 直接把 diskSpace、连接池之类的细节公开出去；与仓库其它模块统一成 `never`。

**⑨ 不要在 WebFlux 模块里加 `asura-webmvc-deps`。** MVC 与 WebFlux 两套自动配置同时存在会打架，
本项目其它 `webmvc` 模块靠那个 pom 带 `starter-web`，`asura-webflux` 只能走 `starter-webflux`。

**⑩ `@RequestParam(defaultValue = "0") int max` 分不清"没传"和"传了 0"。** 实测 `?max=0` 与 `?max=-3`
都按默认值推了 10 条——客户端明确要 0 条却收到 10 条，联调时几乎查不出来。改成
`@RequestParam(required = false) Integer max`：`null` 才走默认值，`<= 0` 直接 400。

**⑪ 配置是 `long`，中间某一层 `(int)` 强转就会翻脸。** 控制器原来写 `int timeout = (int) properties.downstreamTimeoutMillis()`，
把超时配成 `3000000000`（约 34 天）时强转成 `-1294967296`，于是 `sensorLatency >= 负数` 恒为真，
`/api/rooms` 把三个机房**全标成 `degradedExpected=true`**；而 `/api/rooms/sh-1/summary` 走的是 `long`，
超时 34 天根本不会触发，老老实实回 `LIVE`——两个接口互相打脸，两个都是 200。
现在全程 `long`（`RoomViewResponse.of` / `RoomProfile.slowDownstream` 都收 `long`），
配置侧再加上限 1 小时，把"34 天超时"这种配置错误变成启动失败。

**⑫ health 组件名取成 `readingStream`，容器直接起不来。** `ReadingStream` 的默认 bean 名就是 `readingStream`，
`@Component("readingStream")` 与之同名，启动抛 `ConflictingBeanDefinitionException`。
麻烦的是纯单测不走容器、102 条全绿，一到 `StreamApiIT` 22 条全 error（上下文加载失败，`@SpringBootTest` 的
失败还会被缓存成 "failure threshold exceeded" 把真实原因埋在第二个 `Caused by` 里）。组件名改成
`readingStreamHealth`，actuator 里就按这个名字出现。

**⑬ 健康检查只证明"进程还在"，不证明"还在出数据"。** 采样循环被异常杀掉之后 `/actuator/health` 依旧 `UP`、
`/api/stats` 依旧 200，只有 `producerAlive=false`。改前 K8s 探针看的是前者，所以这种停摆能一直躺到有人
发现监控图不动为止。

**⑭ 截断没有回执，客户端只能靠数数猜。** `?max=999999` 被截到 100 时，客户端收到 100 条就结束了，
和"机房只有 100 条"在协议上完全一样。补 `X-Max-Events` 响应头之后，客户端不需要猜：
头里的数就是这次实际会推的条数。同理不传 `max` 时头里写默认值 10。

- **`forEach` 包一个 try，"隔离"就是假的**：一个机房抛异常，同一轮排在它后面的机房全部没有读数，
  `productionFailures` 也只加 1。隔离要落在被循环的那个对象上——每个机房自己一把 try。
- **降级不是"什么都不热"**：`degraded(...)` 里把 `overheating` 写死成 `false`，又慢又热的机房就会返回
  `{celsius: 27.8, threshold: 26.0, overheating: false}`。温度给了基准值，判定就必须拿同一个值算，
  否则前端按布尔字段判断永远不会报警。

## 7. 测试

```bash
# 112 条单元：不启 Spring、不连网络
mvn -B -pl asura-webflux -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# + 22 条集成：真起 Netty（RANDOM_PORT），全部走真实 HTTP
mvn -B -pl asura-webflux -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **298/298 = 100%**，分支 **116/116 = 100%**，方法 95/95，类 20/20（`verify -Pcoverage` 读
`target/site/jacoco/jacoco.xml`）。此前 `ReadingStream.publish` 的失败分支一直空着，
这一轮证实它其实可达（见第 7 节末尾那条），顺手补成了 `publishFailures` 指标。

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `service/RoomAggregatorTest` | 9 | 快机房 LIVE、过热按超出阈值的度数算告警、慢机房降级、超时阈值真的生效、未知机房在订阅前就抛、**降级时的过热判定跟着基准值算（又慢又热的机房不能报不热）** |
| `service/ReadingStreamTest` | 9 | 多播到每个订阅者、机房之间互不串流、背压丢尾（20 条 / 缓冲 8 / 丢 12）、活跃订阅计数、停止时 complete、无订阅时 publish 不炸、停机后 publish 计入 `publishFailures`、**一个机房抛异常不带停同一轮**、**连机房清单都拿不到时只记一次失败** |
| `service/ReadingStreamProducerTest` | 8 | `start()` 后每个机房都在推、采样值在基准 ±1.5 且一位小数、`stop()` 真的 dispose、重复 stop 幂等、停机后 publish 无害、**单轮异常不杀循环且计数**、`producerAlive` 三态、interval 报错只记日志 |
| `service/ReadingStreamHealthIndicatorTest` | 3 | 采样循环活着时 `UP` 且带五项 detail、`stop()` 之后 `DOWN`、**只丢包不判死**（慢客户端不是故障） |
| `service/DiagnosisServiceTest` | 5 | 阻塞调用跑在 `boundedElastic-*` 而不是 `reactor-http-nio-*`、耗时被 1000ms 截断、未知机房直接抛、**真的阻塞了配置的 30ms（先空跑热身，再连计 10 轮、总耗时 ≥ 240ms；单次 30ms 会被首轮冷启动开销盖住，删掉 `parkNanos` 也照样绿）** |
| `service/RoomCatalogTest` | 6 | 三个机房的配置、`find` 空结果、`require` 抛 `RoomNotFoundException`、`all()` 排序、**倒序输入也必须排成升序（默认表是 `Map.of` 建的，迭代顺序按 JVM 随机加盐，碰巧有序时排序比较器被改成恒等比较也抓不到）** |
| `web/RoomControllerTest` | 8 | `degradedExpected` 由「机房下游耗时 vs 全局超时」算出、单机房详情、聚合结果与配置表名称合并、降级 source 不被改写成 LIVE、诊断映射、**超时超过 int 范围时不许溢出成负数** |
| `web/StreamControllerTest` | 10 | SSE 帧带 `id`/`event`、不传 `max` 取默认 10、`max` 超限截到 100、正常 `max`、未知机房在订阅前拒掉、stats 计数、`max=0` 与负数报错、**响应头 `no-cache` + `X-Accel-Buffering: no`**、**`X-Max-Events` 写生效条数（截断 / 显式 / 不传三种）** |
| `web/ApiExceptionHandlerTest` | 24 | 404 + `ROOM_NOT_FOUND`、400 + `INVALID_ARGUMENT`、两个码不同；**第四轮补**：404/405/415/406 各自的中文信封与 `code`、405 无支持列表、415 无内容类型、406 无产出类型、参数类型错（有/无方法参数）、普通 `TypeMismatchException`、请求体读不出来（`INVALID_BODY`）、`NumberFormatException` 有/无消息、原因链自引用、路径与参数名的三种回退（含「名字拿不到」的两层回退）；**第五轮补**：405/406/415/参数分支/请求体分支的 `title` 与 `NumberFormatException` 的 `code`（此前只断言 `status` + `detail`，删掉 `setTitle` 也照样绿） |
| `web/dto/ResponseMappingTest` | 4 | 四个 DTO 的 `of` 逐字段对应（每个字段值互不相同，错位立刻暴露） |
| `config/WebfluxPropertiesTest` | 6 | 三个正数校验、`default-max-events` 非正、max-events 上下限关系（**含 `limit == default` 合法**）、**超时上限（1 小时，正好等于要通过）** |
| `domain/*Test` | 15 | 机房/采样/聚合结果三条记录的校验（含 `null` 与空白两条分支）与降级判定；**第五轮补**：温度端点 -50/200 合法、耗时 0 合法、`live`/`degraded` 恰等于阈值不算过热 |
| `AsuraWebfluxApplicationTest` | 4 | 两个注解、构造器无副作用、`main` 委托 `SpringApplication.run` |

| 集成测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `StreamApiIT` | 22 | 真 HTTP 拉 SSE、默认与上限条数、未知机房 404、机房列表、LIVE 与 DEGRADED 两条摘要、诊断落在弹性线程、订阅计数归零、`?max=abc` 400 + `INVALID_ARGUMENT`、`?max=0` / `?max=-3` 400、`degradedExpected` 与 `source` 自洽、stats 的 `producerAlive`、actuator 不吐组件明细；**第四轮补**：未知路径 / 不支持的方法 / Accept 不满足 / `?max=abc` / `?max=0` 五条，每条都断言响应里没有 `timestamp`（即没落回默认错误体）；**第五轮补**：SSE 响应头 `no-cache` + `X-Accel-Buffering: no`、`X-Max-Events` 在真端口下等于上限值 |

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
- **`producerAlive` 与 `productionFailures` 才是"停摆"的观测点**：采样循环被异常杀掉后，HTTP、actuator、
  `/api/stats` 全都正常，只有这两个字段会变。测试里用 Mockito 让 `catalog.all()` 第一轮抛异常、之后正常，
  `awaitUntil` 收到数据即证明 interval 没被取消。
- **包级方法（`@PostConstruct void start()`）的测试必须和生产类同包**。`ReadingStreamHealthIndicator` 在
  `config` 包，测试原先也放在 `config`，调用 `stream.start()` 编译就报"不是公共的"。挪到 `service` 包即可，
  不必为了测试把 `start()/stop()` 改成 `public`。
- **"这个分支构造不出来"往往是没找对入口**。原来 README 写着 `ReadingStream.publish`
  的失败分支不可达，理由是"停机后再 publish 仍是 `FAIL_ZERO_SUBSCRIBER`"。实测是反的：
  `stop()` 里 `tryEmitComplete()` 之后，`tryEmitNext` 返回 `FAIL_TERMINATED`，
  一次 `stop()` + 两次 `publish` 就能把它走到、两次都计数。覆盖率缺口当场补上，
  这个分支也从"一条 debug 日志"升级成了 `/api/stats` 里的 `publishFailures`——
  循环还活着、每轮都在跑，但写进去的流已经终止，属于第三种"静默不出数据"。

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
