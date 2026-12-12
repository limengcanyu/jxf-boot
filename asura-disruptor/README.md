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
java -jar asura-disruptor/target/asura-disruptor-1.1.0-SNAPSHOT.jar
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

# type=fail 演示消费失败：日志记一笔，failed 加一，后续消息继续
curl -s -o /dev/null -X POST localhost:8179/api/disruptor/messages \
  -H 'Content-Type: application/json' -d '{"type":"fail","payload":"boom"}'
curl -s localhost:8179/api/disruptor/stats
# {"processed":1,"failed":1,"remainingCapacity":1024,"bufferSize":1024}
```

**为什么是 202 不是 200**：消息只是进了环，还没被消费。返回 200 会让人以为业务已经处理完。

**`remainingCapacity` 是瞬时值**，下一次消费就会变。判满只有发布时 `tryPublishEvent` 的返回值说了算，不能拿这个数去"预判能不能发"。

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
mvn -pl asura-disruptor -am test
```

13 条纯单元（不是 `*IT`：测试自己起 Disruptor 线程，不依赖外部环境）。

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `MessageProcessingTest` | 3 | 事件复用与 reset、正常消费计数、失败计数 |
| `DisruptorConfigTest` | 3 | 非 2 的幂拒绝、0/1 拒绝、合法值建出对应大小的环 |
| `DisruptorPipelineTest` | 3 | 50 条有序消费、环满拒绝、**消费异常后链路继续** |
| `DisruptorControllerTest` | 4 | 202、空 type 400、stats 四字段、环满异常映射 429 |

`rejectsWhenFull` 刻意不假设"第几条被拒"：消费者可能在两次 publish 之间取走第一条、让槽位提前释放，写死"第 5 条必被拒"在慢机器上会偶发失败。现在是一路发到被拒为止，只断言"被拒了，且被拒前写入不超过环容量"。

## 8. 踩过的坑

**环大小配成非 2 的幂，运行期才出问题。** 不会抛异常，只是 `sequence & (size - 1)` 取到错的槽，表现为偶发丢消息或两条消息串味。现在启动就校验。

**`@Bean(destroyMethod = "shutdown")` 是必须的。** 少了它，JVM 退出时消费线程还在跑，Spring 上下文关闭会等到超时；测试里表现为 fork 的 surefire 进程挂住。

**只有 `Disruptor` 能管生命周期，`RingBuffer` 不能。** 把 `RingBuffer` 单独注册成 Bean 也没用——`RingBuffer` 没有 `shutdown()`，消费线程归 `Disruptor` 管。

**429 不应该从 `RejectedExecutionException` 硬 catch 出来。** 这个 JDK 异常在线程池、`TaskExecutor`、`CompletableFuture` 各处都会出现，`catch` 的边界会越写越宽。换成领域异常 + 统一 handler，语义边界收在自己手里。

**空 `type` 原来能进环。** 消费端只能看到一条无类型消息，统计里既不算成功也不算失败。现在入口就 400。

**测试的时序假设要拆掉。** "环满 → 第 5 条必被拒"依赖"消费者一个字都没取走"，这个前提在慢机器上不成立。改成循环发到被拒为止，只断言发生了拒绝。