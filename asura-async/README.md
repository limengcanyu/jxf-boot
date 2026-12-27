# asura-async

Spring `@Async` 的示例：订单概览页并行取三个下游（用户 / 库存 / 物流），物流超时只降级这一块；
另加一个"异步审计"演示 `@Async void` 的异常如何被兜住。

- 端口：**8101**
- 入口：`GET /api/orders/{orderNo}/overview?skuId=SKU-1`、`POST /api/orders/{orderNo}/audit`
- 无外部依赖，不用 Docker

## 1. 目录结构

```
org.asura.async
├── AsuraAsyncApplication            启动类
├── config/
│   ├── AsyncProperties              async.pool.* / async.downstream.*（record，带默认值）
│   ├── AsyncExecutorConfig          线程池 bean（有界队列 + AbortPolicy + TaskDecorator）
│   └── AsyncConfigurerConfig        AsyncConfigurer：指定执行器 + 未捕获异常处理器
├── tenant/                          横切关注点单独成包（第 7 条举的例子）
│   ├── TenantContext                TransmittableThreadLocal 存租户
│   └── TenantTaskDecorator          提交任务时抓快照（TtlRunnable）
├── domain/                          CustomerInfo / StockLevel / ShippingStatus / OrderOverview
├── service/
│   ├── AsyncFailureRecorder         记录 @Async void 的异常（可断言）
│   ├── DownstreamGateway            3 个 @Async 方法，模拟下游（key 以 FAIL 结尾则抛错，给 502 留入口）
│   ├── OrderOverviewService         并行聚合 + 物流 orTimeout 降级 + 整体总闸
│   └── AuditService                 @Async void，orderNo 以 FAIL 结尾则抛异常（演示用）
├── exception/                       AggregationTimeoutException（超总闸→504）/ DownstreamFailureException（核心下游失败→502）
└── web/                             Controller + dto + ProblemDetail 处理器
```

`DownstreamGateway` 单独成类不是分层洁癖：**`@Async` 靠代理生效**，同类内部调用会退化成同步执行。
旧实现把调用方和被调用方写在一个类里，注释还老实写着"本类中其它异步方法不会异步执行"，最后靠 sleep 掩盖。

## 2. 启动

```bash
mvn -pl asura-async -am spring-boot:run
```

启动约 4 秒。线程池参数会打在启动日志里，改配置后先看这一行确认生效：

```
异步线程池已配置 core=4 max=8 queue=100 prefix=asura-async-
```

## 3. 接口

### 订单概览（并行 + 降级）

```bash
curl -s -H 'X-Tenant-Id: acme' \
  'localhost:8101/api/orders/ORD-1/overview?skuId=SKU-1'
```

```json
{"orderNo":"ORD-1",
 "customer":{"customerId":"C-ORD-1","name":"张三","tenant":"acme","workerThread":"asura-async-1"},
 "stock":{"skuId":"SKU-1","available":42,"tenant":"acme","workerThread":"asura-async-2"},
 "shipping":{"status":"运输中","degraded":false,"tenant":"acme","workerThread":"asura-async-3"},
 "costMillis":130}
```

三个字段里都带 `tenant` 与 `workerThread`，不是给前端看的：它们是**排查异步问题的第一现场**——
租户没传过去、任务没跑到池里，一眼就能看出来。`costMillis` 同理，
默认配置（60/90/120ms）下约 130ms，说明是并行取最大而不是三者相加（270ms）。

### 异步审计（202 + 后台执行）

```bash
curl -s -X POST -H 'Content-Type: application/json' -H 'X-Tenant-Id: acme' \
  -d '{"reason":"客户投诉复核","operator":"ops-1"}' \
  localhost:8101/api/orders/ORD-1/audit
```

```json
{"orderNo":"ORD-1","acceptedAt":"2026-12-08T11:34:08.982757Z"}
```

返回 **202** 而不是 200：任务还没做完，别让调用方以为已经落库。
`reason` 必填（`@NotBlank`），把校验放在入口，后台任务就不用再判空。

### 错误响应

| 场景 | 状态码 | `title` | 附加字段 / 头 |
| :--- | :--- | :--- | :--- |
| 缺 `reason`、超 128 字 | 400 | 参数校验失败 | `errors` |
| JSON 坏掉 | 400 | 请求体格式错误 | — |
| 未知路径 | 404 | 资源不存在 | `detail` 回显路径 |
| 方法不支持（如 `PUT /api/orders/{no}/overview`） | 405 | 请求方法不支持 | `detail` 带方法名 |
| `Content-Type` 不支持 | 415 | Content-Type 不支持 | `detail` 带传入类型 |
| `Accept` 只接受 `text/plain` | 406 | 无法满足 Accept | — |
| 线程池满（队列 100 用尽） | 503 | 异步任务被拒绝 | **`Retry-After: 1`** |
| 核心下游（客户/库存）失败 | 502 | 下游调用失败 | `detail` 只说依赖不可用，原因只进服务端日志 |
| 聚合超过总闸（`overall-timeout`） | 504 | 下游响应超时 | `detail` 带 orderNo 与时限 |

503 是这套配置的核心取舍：队列**有界 + `AbortPolicy`**，池满时立刻抛 `TaskRejectedException`，
翻译成"服务繁忙，请稍后重试"。而不是无限队列——那只是把失败从"现在"推迟到"OOM 那一刻"。

**502 是"对方错了"，不是"我们错了"**：核心下游（客户/库存）失败原来抛的是
`CompletionException`——它不匹配任何 `@ExceptionHandler`，最后落成 **500**。500 的含义是
"服务端代码有缺陷"，值班的人会去翻堆栈、发告警；把依赖故障报成 500，等于每天制造一次假告警，
真出缺陷时反而没人看。现在改成 `DownstreamFailureException` → 502，响应体只说"依赖服务暂时不可用"，
不把下游的内部异常文案透给调用方。`GET /api/orders/SO-FAIL/overview` 可以复现（客户服务以 `FAIL` 结尾时抛错）。

**三种"没拿到数据"必须分开报**：502 依赖明确失败了、503 我们自己忙不过来、504 依赖太慢还没回。
改前实测红态堆栈是 `CompletionException: java.util.concurrent.ExecutionException:
java.lang.IllegalStateException: 客户服务不可用`——除了状态码错，还多垫了一层 `ExecutionException`：
`allOf(...).get()` 抛的是 `ExecutionException`，它的 `cause` 才是下游真正抛的东西，而原来的
`rootCause(e)` 只剥 `CompletionException` 不剥 `ExecutionException`，于是 `new CompletionException(e)`
把包装层又套了一遍。现在用 `e.getCause()` 直接取下游异常（`Objects.requireNonNullElse(e.getCause(), e)`）。

**504 是"等不起"，不是"写错了"**：聚合接口有总闸 `async.downstream.overall-timeout`（默认 8s）。
改之前只有物流那一路有 `orTimeout`，customer 和 stock 是无限等——实测把 customer 拖到 3 秒，
接口就结结实实等 3.2 秒并返回 200；真实下游没配超时（或者默认 60 秒）时，一个卡住的下游就占住
一个 Tomcat 线程直到它自己回来，并发一上来线程池先满、日志里却一条告警都没有。
总闸触发时**不再等剩下那两路**，直接 504：核心数据没回来，拼一份"部分为空"的响应比失败更糟——
调用方会把它当成功存下来。`overall-timeout` 必须大于 `shipping-timeout`，否则物流降级永远走不到。

**503 必须带 `Retry-After`**：只回"请稍后重试"而不说"多久"，客户端只能立刻重试，正好再打满一次队列。
1 秒是按"队列 100 条、8 个 worker、单任务百毫秒级"估的保守值（实测 150 并发打满时队列要 1~2 秒排空）。

框架抛的 404/405/406/415 由覆写的 `handleExceptionInternal` 统一译成中文。
不覆写的话父类默认实现回的是英文原话——实测 `No static resource api/nope.`、
`Method 'PUT' is not supported.`、`Content-Type 'text/plain;charset=UTF-8' is not supported.`、
`Acceptable representations: [application/json, application/*+json].`，标题是 `Not Found` / `Method Not Allowed` 等等。

## 4. 容易踩的坑

1. **`TransmittableThreadLocal` 自己不会跨线程池**。它只保证"线程池提交任务时能抓快照"，
   前提是你真的在提交处包了 `TtlRunnable`。本模块靠 `TenantTaskDecorator` 做这件事；
   手动 `new Thread()`、或另一个没装装饰器的池，照样拿不到上下文。旧实现只声明了 TTL 就在
   接口里返回"上下文已传递"，实际一直是 null。
2. **`@Async` 的异常默认只打一行日志**。`Future`/`CompletableFuture` 的异常调用方 `join()` 时能拿到，
   但 `void` 方法的异常没有任何返回值可接——必须配 `AsyncUncaughtExceptionHandler`，否则就是"任务没执行，
   但没人知道"。
3. **Spring Framework 7 不再自动发现 `AsyncUncaughtExceptionHandler` 类型的 bean**。只声明一个 handler
   bean 是不生效的（本项目实测：改了配置仍红），必须实现 `AsyncConfigurer` 的
   `getAsyncUncaughtExceptionHandler()`。想确认自己有没有踩到，就看 `@Async void` 方法抛错后
   你的 recorder 里有没有东西。
4. **`AsyncConfigurer.getAsyncExecutor()` 返回哪个池，决定了"没写名字的 `@Async`"跑在哪**。
   本模块所有 `@Async` 都显式写了 `@Async("asyncTaskExecutor")`，不依赖"容器里恰好只有一个 Executor"。
5. **队列容量和 `CallerRunsPolicy` 是一对坑**。旧实现 `maxPoolSize=200 + queueCapacity=10 + CallerRunsPolicy`：
   池一满就把任务回压到 Tomcat 请求线程上执行，接口看起来没报错，实际是"异步变同步、还抢了 Web 线程"。
6. **`spring.task.execution.*` 只管 Boot 自带的那个执行器**，对自定义 `ThreadPoolTaskExecutor` 完全无效。
   旧配置在 dev profile 里写了 4 行 `spring.task.execution.*`，和自定义池毫无关系，纯死配置。
7. **`@ConfigurationProperties` 和 `@Value` 混用等于白写**。类上标了 `async.task` 前缀、字段却用
   `@Value("${corePoolSize: 10}")`，改 `async.task.core-pool-size` 不会生效，改 `corePoolSize` 才会——
   而这个名字跟前缀毫无关系。统一用 record + 前缀，一处改全处生效。
8. **降级体跑在调度线程上**。`orTimeout` 超时后执行 `exceptionally` 的是 `CompletableFuture` 的延时调度线程，
   那里没有 TTL 上下文，`TenantContext.get()` 只会拿到 null。要在请求线程先取好租户再传进去
   （`ShippingStatus.unavailable(orderNo, tenant)` 就是这么来的），否则降级数据会丢掉租户。
9. **别用 `while (!future.isDone()) Thread.sleep(1000)` 等异步结果**。白等一个轮询间隔，
   还把线程钉死一秒起步。用 `allOf(...).join()`，或者 `future.get(timeout, unit)`。
10. **日志包名写错，debug 一条都打不出来**。旧实现写的是 `logging.level.com.spring.boot=DEBUG`，
    而代码里是 `org.asura.async`，等于全程 INFO。调异步问题时先把包名和级别核对一遍。
11. **失败记录器不能无界**。`AsyncFailureRecorder` 原来用 `CopyOnWriteArrayList` 全量累积：
    下游全挂时失败会连续刷屏，这个"记录器"就成了比它监视的服务更早 OOM 的那一个。
    现在只保留最近 100 条明细、另用计数器记总数（`totalFailures()`）；排查看窗口，趋势看计数。

12. **`allOf(...).join()` 没有时间上限**。物流那一路加了 `orTimeout` 不代表整个接口有超时——
    另外两路是无限等。改前实测 customer 拖 3 秒，接口等 3.2 秒返回 200，看起来"就是慢一点"，
    实际已经占住一个 Tomcat 线程 3 秒。改成 `get(overallTimeout, MILLISECONDS)`，超时抛
    `AggregationTimeoutException` → 504。`orTimeout` 只管单个 future 的"降级判定"，
    总闸管的是"这个请求还能不能按时给出答案"，两件事不能只做一件。

13. **依赖失败别让它落成 500**。`@Async` 方法返回的 future 在 `allOf(...).get()` 里失败会抛
    `ExecutionException`；随手 `new CompletionException(...)` 抛出去，没有任何 handler 接它，
    最后就是 500——和"我们的代码有 bug"混在一起。要么抛自有异常并映射 502，要么明确它就是 500 的语义。
    顺带：`ExecutionException` 也是包装层，剥 cause 时别只盯着 `CompletionException` 一种。

## 5. 测试

```bash
# 单元测试 52 条，行 207/207、分支 34/34、方法 67/67，全 100%，不启 Spring
mvn -B -pl asura-async -am test

# 集成测试 12 条（3 行为 + 7 HTTP + 1 降级 + 1 总闸），约 20 秒，不需要 Docker
mvn -B -pl asura-async -am verify -Pintegration
```

单元测试按"一层一个类"铺开，全部不启容器：

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `AsyncPropertiesTest` | 3 | `pool`/`downstream` 缺省时的默认值、配了值不被覆盖、**默认总闸大于物流超时**（否则降级走不到） |
| `AsyncExecutorConfigTest` | 4 | 核心/最大线程数、有界队列、Abort 拒绝策略、keepAlive、线程名前缀、装饰器真的把租户带进池 |
| `AsyncConfigurerConfigTest` | 2 | 返回注入的执行器；未捕获异常真的交到 `AsyncFailureRecorder` |
| `AsyncFailureRecorderTest` | 5 | 记录内容含方法名/异常类型/消息、`snapshot` 只读、累积与清空、只留最近 100 条但计数全量 |
| `AuditServiceTest` | 2 | 正常单号不抛、`FAIL` 结尾必须抛（否则 handler 收不到） |
| `DownstreamGatewayTest` | 5 | 三个下游返回的租户与线程名、线程中断时抛错并保留中断标记、**`FAIL` 结尾抛错（给 502 留入口）** |
| `OrderOverviewServiceTest` | 8 | 正常聚合、只降级物流、降级体保留请求线程租户、**核心数据失败抛 `DownstreamFailureException` 且 cause 不带 `ExecutionException`（不是 `CompletionException`）**、**总闸到点抛 `AggregationTimeoutException` 且不挂死**、**中断时保留中断标记**、`rootCause` 三种入参 |
| `OrderOverviewControllerTest` | 7 | 视图字段映射、`finally` 清租户、缺省租户与 skuId、审计 202、空原因 400、坏 JSON 400 |
| `ApiExceptionHandlerTest` | 8 | 线程池满映射 503、503 带 `Retry-After`、**核心下游失败映射 502 且不透下游文案**、**聚合超时映射 504**、框架 404 两种斜杠、405/415/406 中文、其它 4xx/5xx |
| `TenantContextTest` | 4 | TTL 语义边界（见下） |
| `AsuraAsyncApplicationTest` | 1 | 启动类 main |

- `TenantContextTest`（4 条）：TTL 的语义边界。关键一条是"先 prime 线程再设租户 → 无装饰器读不到"，
  证明 TTL 只在**建线程/提交任务的那一刻**抓快照，不是"设了就全局可见"。
- `AsyncBehaviorIT`（3 条）：租户进到每个 worker 且线程名前缀是 `asura-async-`；
  三下游并行总耗时 < 500ms（串行需要 270ms 起步）；**`@Async void` 抛错被 recorder 接住**。
- `AsyncApiIT`（7 条）：租户头透传到三个字段、无头时 `public` 兜底、审计 202、
  缺 `reason` 400 并指出字段、坏 JSON 400 而不是 500、框架 404/405/415/406 全是中文信封、
  **`SO-FAIL` 的核心下游失败回 502**（改前是 500，红态堆栈见第 3 节）。
- `AsyncDegradeIT`（1 条）：物流 500ms / 超时 100ms → 只降级物流字段，整体 < 450ms，
  且降级体保留了请求线程的租户。
- `AsyncOverallTimeoutIT`（1 条）：customer 2s / 总闸 200ms → **504 且 1.5 秒内返回**。
  改前这条会是"等 2 秒返回 200"，测试永远红不了，只有压测和线上才会暴露。

全部等待都用 `Wait.until`（`asura-test`），没有一处 `Thread.sleep` 赌时间——
异步测试里 sleep 短了会偶发红、长了拖慢构建，是最典型的反模式。

## 6. 上生产前请自查

1. **线程池要按下游 SLA 定，不是按 CPU 核数**。这里的 4/8 只是为了 demo 可观测；
   真实项目按"峰值并发 × 单任务耗时"估，并且不同下游分池——一个慢下游不该把核心业务的线程吃干。
2. **`AsyncUncaughtExceptionHandler` 里要接告警**，`AsyncFailureRecorder` 只是把异常留在内存里给测试用。
   生产环境换成日志 + 指标 + 告警平台，并带上方法名与参数摘要（参数里的敏感字段先脱敏）。
3. **异步任务不能依赖请求作用域**。`TenantContext` 是手写的 TTL，不是万能的；
   `RequestContextHolder`、`SecurityContext`、`@RequestScope` bean 在池线程里都拿不到，
   要么显式传参，要么用装饰器一起带过去。
4. **异步 + 事务是两件事**。`@Async` 方法不在调用方事务里，`@Transactional` 也不会跨线程传播；
   需要"提交后再生效"用 `TransactionalEventListener(phase = AFTER_COMMIT)`，别在异步方法里假设数据已提交。
5. **优雅关闭要配**。`waitForTasksToCompleteOnShutdown(true) + awaitTerminationSeconds(10)`
   能少丢一批任务，但超过 10 秒的仍会被砍——长任务需要落库/落队列续跑，不能只靠线程池。
6. **别把 `@Async` 当消息队列用**。进程重启、池满拒绝、任务丢失都没有重试与持久化；
   需要可靠性时用 MQ 或 `JobRunr`/`Spring Batch`，`@Async` 只适合"丢了也不影响正确性"的旁路任务。
7. **202 要配查询入口**。既然告诉调用方"已受理"，就得能查"处理完了没"，
   否则前端只能轮询猜。本模块省掉了这层，真实项目里补一个任务状态表。