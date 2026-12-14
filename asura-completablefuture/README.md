# asura-completablefuture

虚拟线程 + `CompletableFuture` 的编排写法。核心是 `AsyncOrchestrator`：把超时、异常、取消统一收口，业务代码只关心任务本身。

## 结构

| 类 | 职责 |
| --- | --- |
| `config/AsyncExecutorConfig` | 虚拟线程执行器 + 有界平台线程池两个 Bean |
| `service/AsyncOrchestrator` | `call` / `parallel` / `anyOf` / `serial` 四种编排 |
| `service/DemoRemoteService` | 模拟三个下游调用（80ms / 100ms / 60ms） |
| `controller/AggregationController` | `GET /api/products/{id}` 并行聚合 |
| `dto/` | `Product` / `Stock` / `Review` / `ProductDetail`——响应体与下游数据结构 |
| `exception/` | `AsyncTaskException` / `AsyncTimeoutException`，都保留原始 cause |

包结构按职责分层：`controller` 只做路由与组装，`service` 放编排，`dto` 放数据结构，`exception` 单独成包。
本模块**不提供统一异常出口**：它是纯编排示例，异常按 Boot 默认处理（`AsyncTaskException` 会变成 500）。
需要统一错误码的，看 `asura-camunda` 的 `exception/GlobalExceptionHandler`。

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
mvn -pl asura-completablefuture -am test            # 单元：25 条，行覆盖 127/127 = 100%
mvn -pl asura-completablefuture -am -Dtest='*IT' test  # 集成：3 条
```

单元测试 25 条：

- `AsyncOrchestratorTest`（15 条）：返回值、异常传播、超时中断、并行顺序、并行失败、整体超时、最快成功、跳过失败、全部失败、串行依赖，加上四条"边角语义"——空任务列表立刻拒绝、等待中被中断（并行/单任务各一条）、提交后开跑前被取消的任务直接跳过、两个都瞬间成功时只会有一个赢家。
- `AggregationControllerTest`（2 条）：三块数据顺序正确；`costMillis < 240ms`，串行实现会立刻变红。
- `AsyncExecutorConfigTest`（3 条）：虚拟线程执行器提交的任务 `isVirtual()` 为真；平台线程池核心 8 / 最大 32 / 队列 200 / `CallerRunsPolicy`——这些参数被改成无界队列或 `AbortPolicy`，系统在压力下就不是反压而是 OOM 或丢任务；线程名带 `asura-io-` 序号且是守护线程。
- `DemoRemoteServiceTest`（2 条）：三路下游正常返回；被中断时转 `IllegalStateException` 并**回填中断标记**（吞掉中断等于让上层把"被取消"看成"正常结束"）。
- `AsuraCompletablefutureApplicationTest`（3 条）：注解、构造器、`main` 原样委托。

中断类用例统一写成"起一个线程跑、主线程 100ms 后 interrupt、join 后断言异常类型与 cause"，
不用 `Thread.sleep` 断言时序；两个"瞬间成功"的用例靠一个当场执行任务的 inline `ExecutorService`
把时序固定成"注册回调时 future 已完成"，才确定性覆盖到"赢家已有人选"的分支。

HTTP 层用 `mvn -pl asura-completablefuture -am verify -Pintegration`，`AggregationApiIT` 3 条：字段名与顺序稳定、`costMillis` 反映并行、路径参数非数字返回 400（不是 500）。
