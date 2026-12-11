# asura-completablefuture

虚拟线程 + `CompletableFuture` 的编排写法。核心是 `AsyncOrchestrator`：把超时、异常、取消统一收口，业务代码只关心任务本身。

## 结构

| 类 | 职责 |
| --- | --- |
| `config/AsyncExecutorConfig` | 虚拟线程执行器 + 有界平台线程池两个 Bean |
| `service/AsyncOrchestrator` | `call` / `parallel` / `anyOf` / `serial` 四种编排 |
| `service/DemoRemoteService` | 模拟三个下游调用（80ms / 100ms / 60ms） |
| `web/AggregationController` | `GET /api/products/{id}` 并行聚合 |

```java
List<T> results = orchestrator.parallel(tasks, Duration.ofSeconds(2));
```

## 五个容易踩的坑

1. **`cancel(true)` 不会中断 `supplyAsync` 的任务**。它只把结果标记成取消，正在 `sleep` 或阻塞在 IO 上的线程会继续跑。`AsyncOrchestrator.supply` 自己持有执行线程引用，取消时补一次 `interrupt()`。
2. **`anyOf` 返回的是"第一个完成"，失败也算完成**。要"最快成功"必须自己用 `whenComplete` 挑第一个成功的结果，见 `anyOf` 实现。
3. **不要用默认的 `ForkJoinPool.commonPool`**。它全 JVM 共享，一个模块的慢任务会拖累所有模块。统一注入自己的执行器。
4. **队列无界时 `maximumPoolSize` 永远用不上**。`LinkedBlockingQueue` 不设容量，线程数涨到 core 就不再涨，任务全堆在队列里直到 OOM。这里用 `ArrayBlockingQueue(200)` + `CallerRunsPolicy`。
5. **`exceptionally` 里返回 null 等于吞掉异常**。调用方分不清"结果是 null"还是"任务失败了"。这里统一抛 `AsyncTaskException`，原始异常放 cause。

另外，`orTimeout(...).exceptionally(ex -> ex.getCause().getMessage())` 在超时场景会 NPE——`TimeoutException` 没有 cause。

## 运行

端口 **8187**。

```bash
# 第一次先装依赖（-am 只能配 install/package，配 spring-boot:run 会把根聚合 pom 也带进来）
mvn -pl asura-completablefuture -am install -DskipTests
mvn -pl asura-completablefuture spring-boot:run

curl http://localhost:8187/api/products/1
```

返回体里的 `costMillis` 约 100ms；把三个调用改成串行约 240ms。

## 测试

```bash
mvn -pl asura-completablefuture -am test
```

纯单元测试 10 条，约 2.5 秒：返回值、异常传播、超时中断、并行顺序、并行失败、整体超时、最快成功、跳过失败、全部失败、串行依赖。
