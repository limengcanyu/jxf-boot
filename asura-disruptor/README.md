# asura-disruptor

内存队列 Disruptor 4.0 的生产写法：Spring 管理生命周期、多生产者、满了拒绝、异常不中断消费。

## 结构

| 类 | 职责 |
| --- | --- |
| `event/MessageEvent` + `MessageEventFactory` | 事件对象，预分配复用 |
| `handler/MessageEventHandler` | 消费者，委托 `MessageProcessor` |
| `handler/MessageProcessor` | 业务处理 + 计数 |
| `handler/LoggingExceptionHandler` | 消费异常记录后继续 |
| `config/DisruptorConfig` | 装配 Disruptor，`destroyMethod = shutdown` |
| `service/MessagePublisher` | `tryPublishEvent` 发布，满则拒绝 |
| `web/DisruptorController` | `POST /api/disruptor/messages`、`GET /api/disruptor/stats` |

## 四个必须改掉的默认写法

1. **Bean 没有销毁方法**。原实现把 `RingBuffer` 暴露成 Bean，Disruptor 自己从来没被 shutdown，消费线程一直活着，应用停不掉。现在 `Disruptor` 本身是 Bean，`destroyMethod = shutdown`。
2. **`ProducerType.SINGLE` 配多线程生产**。Spring MVC 每个请求一个线程，用 SINGLE 会让序号竞争出错，表现为丢消息或事件错位。这里用 `MULTI`。
3. **`ringBuffer.next()` 在环满时自旋阻塞**。请求线程被拖住，并发一高 Tomcat 线程池就满了。改用 `tryPublishEvent`，失败抛 `RejectedExecutionException`，接口返回 429。
4. **消费者里 `Thread.sleep(1000)`**。消费线程是单线程串行，睡 1 秒等于整条链路吞吐上限 1 TPS。业务处理必须轻，重活转异步或批量。

另外，默认的 `FatalExceptionHandler` 遇到异常会让该消费者线程直接退出，之后消息全堆积。`LoggingExceptionHandler` 记录后继续，适合"跳过坏消息"的场景；如果业务要求严格顺序且不能跳过，应该停下来告警。

## 配置

```properties
asura.disruptor.buffer-size=1024        # 必须是 2 的幂，配置错了启动直接失败
asura.disruptor.wait-strategy=SLEEPING  # BLOCKING / SLEEPING / YIELDING
```

- `BLOCKING`：CPU 最省，延迟最高，适合吞吐优先；
- `SLEEPING`：自旋 + sleep，折中，默认；
- `YIELDING`：纯自旋，延迟最低，CPU 占用高。

## 运行

```bash
mvn -pl asura-disruptor -am spring-boot:run

curl -X POST http://localhost:8080/api/disruptor/messages \
  -H 'Content-Type: application/json' -d '{"type":"order","payload":"hello"}'
curl http://localhost:8080/api/disruptor/stats
```

`type=fail` 可以演示消费失败：消息被 `LoggingExceptionHandler` 记一笔，`failed` 计数加一，后续消息继续消费。

## 边界

Disruptor 是**单机内存队列**：进程重启消息就没了，也没有多实例广播。要持久化、跨实例消费请用 Kafka / RocketMQ。它适合"进程内高频事件、允许丢"的场景，比如埋点、日志聚合、状态刷新。

## 测试

```bash
mvn -pl asura-disruptor -am test
```

纯单元测试 5 条：事件复用与 reset、正常消费计数、失败计数、50 条消息有序消费、环满拒绝。
