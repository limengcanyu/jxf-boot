# asura-disruptor

进程内内存队列 Disruptor 4.0 的生产写法：Spring 管理生命周期、多生产者、满了拒绝而不是卡住、消费异常不中断链路。

## 1. 这个模块解决什么问题

Disruptor 的官方示例几乎都是"单线程生产 + 一个死循环"的最简形态。搬到 Spring MVC 里，四个默认写法会各自出事，而且都不报错：

| 写法 | 症状 |
| --- | --- |
| `RingBuffer` 暴露成 Bean，`Disruptor` 没人 shutdown | 消费线程一直活着，应用停不掉 |
| `ProducerType.SINGLE` 配多线程写入 | 序号竞争，丢消息或事件错位 |
| `ringBuffer.next()` 发布 | 环满时请求线程自旋等待，Tomcat 线程池被拖死 |
| 消费端 `Thread.sleep(1000)` | 消费是单线程串行，整条链路吞吐上限 1 TPS |

再加一个：默认的 `FatalExceptionHandler` 遇到异常会让该消费者线程直接退出，之后的消息全部堆积，而接口看起来一切正常。

## 2. 运行

```bash
mvn -pl asura-disruptor -am -DskipTests=true clean package
java -jar asura-disruptor/target/asura-disruptor-1.6.10-SNAPSHOT.jar
```

端口 **8179**（原来是 8080，被本机常驻的 surefire 进程占着）。

启动日志里应出现：

```
Disruptor 启动完成 bufferSize=1024 waitStrategy=SLEEPING
Tomcat started on port 8179 (http)
```

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `POST /api/disruptor/messages` | 发布消息，进环成功返回 **202** |
| `GET /api/disruptor/stats` | `processed` / `failed` / `remainingCapacity` / `bufferSize` |

```bash
curl -s -w " [%{http_code}]\n" -X POST localhost:8179/api/disruptor/messages \
  -H 'Content-Type: application/json' -d '{"type":"order","payload":"hello"}'
# {"id":1,"status":"accepted"} [202]

# 空 type 是 400，不会把无类型消息塞进环
curl -s -w " [%{http_code}]\n" -X POST localhost:8179/api/disruptor/messages \
  -H 'Content-Type: application/json' -d '{"type":"","payload":"x"}'
# {"error":"bad-request","message":"type 不能为空"} [400]

# 超长 payload 也是 400：环里 1024 个槽会一直持有 payload，不设上限就是堆不设上限
python3 -c "import json;print(json.dumps({'type':'order','payload':'x'*1048576}))" > /tmp/big.json
curl -s -w " [%{http_code}]\n" -X POST localhost:8179/api/disruptor/messages \
  -H 'Content-Type: application/json' --data-binary @/tmp/big.json
# {"error":"bad-request","message":"payload 过长，最多 65536 个字符，当前=1048576"} [400]

# type=fail 演示消费失败：日志记一笔，failed 加一，后续消息继续
curl -s -o /dev/null -X POST localhost:8179/api/disruptor/messages \
  -H 'Content-Type: application/json' -d '{"type":"fail","payload":"boom"}'
curl -s localhost:8179/api/disruptor/stats
# {"processed":1,"failed":1,"remainingCapacity":1024,"bufferSize":1024}
```

**为什么是 202 不是 200**：消息只是进了环，还没被消费。返回 200 会让人以为业务已经处理完。

**`remainingCapacity` 是瞬时值**，下一次消费就会变。判满只有发布时 `tryPublishEvent` 的返回值说了算，不能拿这个数去"预判能不能发"。

**429 一定带 `Retry-After: 1`**。没有这个头，调用方只能自己猜退避间隔：猜短了继续打满，猜长了消息延迟白白变大。环满通常几十毫秒就缓解，给 1 秒是偏保守的选择。

### 错误响应

所有错误都是同一套 `{"error","message"}`——包括框架层抛的 404/405/406/415：

| 场景 | 状态码 | `error` | `message` 示例 |
| :--- | :--- | :--- | :--- |
| 环满（`tryPublishEvent` 返回 false） | 429 + `Retry-After: 1` | `buffer-full` | `Disruptor 缓冲区已满，拒绝消息 type=order` |
| `type` 为空/空白 | 400 | `bad-request` | `type 不能为空` |
| `type` 超过 64 字符 | 400 | `bad-request` | `type 过长，最多 64 个字符，当前=5000` |
| `payload` 超过 64KB | 400 | `bad-request` | `payload 过长，最多 65536 个字符，当前=5242880` |
| 请求体缺失、JSON 语法错 | 400 | `bad-request` | `请求体缺失或不是合法的 JSON` |
| 路径不存在 | 404 | `not-found` | `资源不存在：/api/nope` |
| 动词不对 | 405 | `method-not-allowed` | `请求方法不支持：DELETE，该路径支持：[GET]` |
| `Content-Type` 不对 | 415 | `unsupported-media-type` | `Content-Type 不支持：text/plain;charset=UTF-8，该路径支持：[application/json, application/*+json]` |
| `Accept` 满足不了 | 406 | `not-acceptable` | `Accept 无法满足：该路径只提供 [application/json, application/*+json]` |

改之前后四条不是这套形状：它们落到 Spring 默认响应 `{"timestamp","status","error","path"}`，
`error` 是英文 `Not Found` / `Unsupported Media Type`；406 更彻底——**body 是空的**，
因为错误响应本身也要走内容协商，客户端不收 JSON 就一层层失败。`GlobalExceptionHandler`
逐条接住这四类，并加 `@Order(HIGHEST_PRECEDENCE)`（Boot 自带的 `ProblemDetailsExceptionHandler`
也处理它们，优先级不定就时中时不中）；406 返回 `byte[]`，字节数组能被任何媒体类型写出，body 一定有内容。

## 4. 类与约定

```
org.asura.disruptor
├── AsuraDisruptorApplication
├── config/DisruptorProperties      asura.disruptor.* 绑定
├── config/DisruptorConfig          装配 + 环大小校验，destroyMethod = shutdown
├── event/MessageEvent              事件对象，环里预分配复用
├── event/MessageEventFactory       预分配工厂
├── handler/MessageEventHandler     消费者，委托 processor
├── handler/MessageProcessor        业务处理 + 计数，type=fail 时抛异常
├── handler/LoggingExceptionHandler 记日志后继续，不中断链路
├── service/MessagePublisher        tryPublishEvent，满则抛 BufferFullException
├── controller/DisruptorController  发布与观测
├── dto/PublishRequest, DisruptorStatsResponse, ErrorResponse
└── exception/BufferFullException, GlobalExceptionHandler
```

约定：

- **`Disruptor` 是 Bean，`RingBuffer` 是它的派生 Bean**。生命周期挂在 `Disruptor` 上（`destroyMethod = shutdown`），`RingBuffer` 只是给发布端用的句柄。
- **事件对象会被复用**，取到后必须覆盖全部字段。`MessageEvent.reset()` 是给测试和手动复用准备的，正常链路里 `tryPublishEvent` 的 translator 已经把所有字段写一遍。
- **发布端抛的是领域异常 `BufferFullException`**，不是 JDK 的 `RejectedExecutionException`。后者同时被线程池、`TaskExecutor` 使用，catch 的边界很容易慢慢扩大。
- **不做 `@NotBlank` 校验**。`asura-webmvc-deps` 只带 `starter-web`，没有 validator，标了注解也不生效——反而让人以为校验过了。空 `type` 由 controller 手工判，抛 `IllegalArgumentException` 走 400。

## 5. 关键实现说明

**`ProducerType.MULTI` 不能省。** Spring MVC 每个请求一个线程，`SINGLE` 只允许一个生产者，多线程写会破坏序号，表现为丢消息或错位。代价是发布路径上有 CAS，吞吐略低——这是必须付的。

**`tryPublishEvent` 而不是 `next()`。** `next()` 在环满时自旋，请求线程被拖住；QPS 一高，Tomcat 的线程池先被打满，然后整站不可用。`tryPublishEvent` 满了立刻返回 false，转成 429 让调用方退避。

**环大小必须是 2 的幂。** Disruptor 用 `sequence & (size - 1)` 取下标，非 2 的幂不报错，只是事件落到错的槽位——表现为"偶发丢消息"，排查成本极高。`DisruptorConfig` 在装配前就校验，配错启动即失败。

**环满被拒也不能消耗 id。** 这条和上一条是同一个症状：日志里 id 跳过 1，看起来像丢了一条。原来用
`tryPublishEvent`，id 只能在 translator 里赋，于是必须先 `incrementAndGet()`——环满被拒的那一次就把 id
用掉了。现在改成 `tryNext()`：先抢槽位（失败抛 `InsufficientCapacityException`，转成 `BufferFullException`
并**保留作 cause**），抢到了才取 id、才填事件。`finally` 里必须 `publish(sequence)`：槽位已经占住，
不 publish 会把后续所有生产者卡死。

**入环前先卡长度，而且要在取 id 之前。** `MessagePublisher.MAX_PAYLOAD_LENGTH = 64KB`、
`MAX_TYPE_LENGTH = 64`。长度校验放在 `incrementAndGet()` 之前，被拒绝的请求不消耗 id——
否则 id 会跳号，排查日志时看着像"有一条消息丢了"。校验也放在 service 而不是只放 controller：
绕过 HTTP 直接调 `publish` 的路径（本地转发、定时任务）同样要挡住。

**消费端必须轻。** 消费是单线程串行，里面一次 1 秒的阻塞就等于整条链路 1 TPS。要调下游就在 `MessageProcessor` 里转异步或批量提交，不要在 `onEvent` 里等。

**异常处理用 `LoggingExceptionHandler` 而不是默认的 `FatalExceptionHandler`。** 后者会让该消费者线程直接退出，之后消息全堆积且接口看不出来。记录后继续适合"跳过坏消息"；如果业务要求严格顺序且不能跳过，那就该停下来告警——这是策略选择，不是默认值。

## 6. 配置项

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | 8179 | |
| `asura.disruptor.buffer-size` | 1024 | 必须是 2 的幂，否则启动失败 |
| `asura.disruptor.wait-strategy` | SLEEPING | `BLOCKING` / `SLEEPING` / `YIELDING` |
| `logging.level.org.asura.disruptor` | DEBUG | |

三种等待策略的实际差别：

- `BLOCKING`：用锁和条件变量等，CPU 最省、唤醒延迟最高，吞吐优先；
- `SLEEPING`：先自旋若干次再 `Thread.yield`/睡，折中，默认；
- `YIELDING`：纯自旋，延迟最低，会吃满一个核。

想直观对比就把 `wait-strategy` 改掉重启，观察 `top` 里消费线程的 CPU。

## 7. 测试

```bash
mvn -pl asura-disruptor -am test                       # 46 条单元
mvn -pl asura-disruptor -am verify -Pintegration       # + 10 条集成
```

行覆盖 **149/149 = 100%**、分支 **41/41 = 100%**、方法 **48/48**、类 **16/16**（`verify -Pcoverage`）。

单元（自己起 Disruptor 线程，不依赖外部环境，所以不是 `*IT`）：

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `DisruptorConfigTest` | 9 | 非 2 的幂 / 0 / 1 拒绝启动；**2 是最小合法环**；合法值建出对应大小的环；三种等待策略映射到三个 `WaitStrategy` 实现，且每个都能真跑通；消费线程名带 `asura-disruptor-` 前缀；**默认异常处理器真的装进 `ExceptionHandlerWrapper`（不是靠 `start()` 兜底的那个）**、`messageRingBuffer` 返回的必须是正在跑的那个环 |
| `DisruptorControllerTest` | 7 | 202 + id、`type` 空白 400、**缺 `type` 字段也是 400**（null 走另一条分支）、stats 四字段、环满映射 429、**缺请求体与坏 JSON 都是统一信封** |
| `DisruptorPipelineTest` | 8 | 50 条有序消费、环满拒绝而不是卡住请求线程、消费异常后链路继续、**超长 payload/type 在环外被拒且不占槽不消耗 id**、64KB 与 64 字符的边界值放行、**环满被拒的那一次也不消耗 id（下一条成功的 id 紧接上一条）**、**入环事件带齐 type/payload/receivedAt 三段**（receivedAt 落在发之前与收到之后之间）|
| `AsuraDisruptorApplicationTest` | 4 | `Disruptor` 与 `RingBuffer` 同一个环、`buffer-size` 绑定、**bean 声明了 `destroyMethod=shutdown`**、`main` 委托 `SpringApplication.run` |
| `MessageProcessingTest` | 3 | 事件复用与 reset、正常消费计数、失败计数 |
| `LoggingExceptionHandlerTest` | 3 | 消费/启动/停止三处异常都只记录不重抛，日志里带 sequence/id/type |
| `MessageEventHandlerTest` | 4 | logger 调到 TRACE 时打逐条日志、调到 INFO 时一条不打、**消费后释放 `payload` 引用**（失败路径也释放，但保留 id/type 给异常日志） |
| `GlobalExceptionHandlerTest` | 8 | 六条框架/业务出口的形状与文案、429 带 `Retry-After`；重点是"拿不到信息"的边界（`getResourcePath()` 为 null/空白、支持方法列表为 null/空集、406 的两条构造） |

集成（真 Tomcat，随机端口）：

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `DisruptorEndpointsIT` | 10 | 202 后 stats 才追上（消费是异步的）、缺/空 `type` 都 400、**超长 payload（64KB+1）与超长 type（64+1 字符）都 400**、**8 线程并发发 200 条不丢且 id 不重复**、`type=fail` 之后链路继续、容量字段取自环、**404/405/415/406 都是同一套信封**（404 还断"没有 `timestamp`/`path`"、406 断"body 不是空的"） |

为什么要 `DisruptorEndpointsIT`：`ProducerType` 配成 `SINGLE` 时单线程发布一切正常，
`DisruptorControllerTest` 那种一条一条打的走法照样绿，只有多请求线程同时写环才会暴露序号冲突——
所以这个用例必须并发打 HTTP，再核对"发出去多少、消费了多少、id 有没有重复"。

`DisruptorConfigTest.strategyOf` 用反射调私有的 `waitStrategy(...)`：Disruptor 4.0 没有公开
`getWaitStrategy()`，但把 `case BLOCKING -> new YieldingWaitStrategy()` 写错是编译得过、
运行也正常的——只有 CPU 占用和延迟不对。

## 8. 踩过的坑

**环大小配成非 2 的幂，运行期才出问题。** 不会抛异常，只是 `sequence & (size - 1)` 取到错的槽，表现为偶发丢消息或两条消息串味。现在启动就校验。

**`@Bean(destroyMethod = "shutdown")` 是必须的。** 少了它，JVM 退出时消费线程还在跑，Spring 上下文关闭会等到超时；测试里表现为 fork 的 surefire 进程挂住。

**只有 `Disruptor` 能管生命周期，`RingBuffer` 不能。** 把 `RingBuffer` 单独注册成 Bean 也没用——`RingBuffer` 没有 `shutdown()`，消费线程归 `Disruptor` 管。

**429 不应该从 `RejectedExecutionException` 硬 catch 出来。** 这个 JDK 异常在线程池、`TaskExecutor`、`CompletableFuture` 各处都会出现，`catch` 的边界会越写越宽。换成领域异常 + 统一 handler，语义边界收在自己手里。

**空 `type` 原来能进环。** 消费端只能看到一条无类型消息，统计里既不算成功也不算失败。现在入口就 400。

**"没拦 `Exception`"不等于"只管 400"。** 404/405/415 是框架抛的，没人接就落到 Spring 默认响应
`{timestamp,status,error,path}`——和这里的 `{error,message}` 两套形状，`error` 还是英文。
406 更隐蔽：它是**空 body**，因为错误响应自己也要内容协商，客户端不收 JSON 就一层层失败。
四类都要逐条显式接住，406 并且要返回 `byte[]`。

**测试的时序假设要拆掉。** "环满 → 第 5 条必被拒"依赖"消费者一个字都没取走"，这个前提在慢机器上不成立。改成循环发到被拒为止，只断言发生了拒绝。

**环里的对象复用，但没有任何地方放手 payload。** `MessageEvent` 的字段由 translator 每条覆盖，看起来"下一条会覆盖掉"，实际上没填到之前，每个槽一直持有它最后一条消息的 `payload`。默认 1024 个槽，每条 1MB 就是最多 1GB 常驻，且消费完、full GC 之后依然活着。实测（1024 槽、100 条各 1MB 独立字符串、消费完 + 3 次 GC）：

| 处理方式 | GC 后堆占用 |
| --- | --- |
| 不清 payload | 206 MB |
| 消费后 `setPayload(null)` | 5 MB |

不能一把 `reset()`：`process` 抛异常时 `LoggingExceptionHandler` 正是靠 `id`/`type` 定位坏消息，`reset()` 会把它们抹成 `0`/`null`。所以只清 `payload`，放在 `finally` 里。

**"消费后放手 payload"只解决了一半：单条能多大，没人管。** 上面那条修完，槽在消费完就松手了；但在**被覆盖之前**，每个槽仍然持有它最后一条消息的 payload，而 `payload` 长度原本是无上限的。实测一条 5MB 的请求直接拿到 202：1024 个槽 × 5MB 就是 5GB，堆是被"正常请求"吃掉的，不是被攻击打垮的——这种最难受，监控上看只是"发了些消息"。现在 `MAX_PAYLOAD_LENGTH = 64KB`、`MAX_TYPE_LENGTH = 64`，64KB × 1024 ≈ 64MB 封顶。**上限要按"环大小 × 单条大小"算，不能只看单条**：单条 5MB 听起来不算离谱，乘上槽数就离谱了。

**缺请求体和坏 JSON 是 `HttpMessageNotReadableException`，不是 `IllegalArgumentException`。** 状态码同样是 400，但 body 换成 Spring 默认的 `{"timestamp","status","error","path"}`，按 `{"error","message"}` 写的客户端拿不到 message。要单独一个 handler。