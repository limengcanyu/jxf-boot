# asura-resilience

Spring Boot 4 下的**服务保护**示例模块，同时演示两套主流方案：**resilience4j**（进程内、基于注解、配置驱动）与 **Sentinel**（阿里系、规则动态、控制台监控）。

## 1. 这个模块解决什么问题

- 限流、舱壁、熔断、重试、超时这五种保护策略在代码里怎么落地，配置写在哪里；
- 被保护策略拒绝时，HTTP 层应该返回什么状态码（这块最容易做错：原代码全部返回 500）；
- resilience4j 的 YAML 配置与运行时 `*Registry` 之间的对应关系（配置写错了很难发现）。

## 2. 快速启动

```bash
mvn -pl asura-resilience -am clean package -DskipTests=true
java -jar asura-resilience/target/asura-resilience-1.6.11-SNAPSHOT.jar
```

默认 profile 是 `resilience4j`，端口 **8142**（8080 归 `asura-admin`）。切到 Sentinel：

```bash
java -jar asura-resilience/target/asura-resilience-1.6.11-SNAPSHOT.jar --spring.profiles.active=sentinel
```

## 3. 端点清单

**resilience4j 侧**（profile `resilience4j`）：

| 端点 | 保护策略 | 说明 |
| --- | --- | --- |
| `/ratelimiter/limiter1` | `@RateLimiter("backendA")` | 3 次/秒，超限返回 429（只接 GET，探活不占配额） |
| `/ratelimiter/limiter2` | `@RateLimiter("backendB")` | 1 次/10 秒，等待 3 秒后仍无令牌则拒绝 |
| `/ratelimiter/limiter3` | `@RateLimiter("backendC", fallbackMethod)` | 3 次/10 秒，超限走 fallback 返回兜底文案 |
| `/bulkhead` | `@Bulkhead("bulkheadA", fallbackMethod)` | 并发 3，超限走 fallback |
| `/circuitbreaker/circuitBreakerNoFallbackMethod` | `@CircuitBreaker("backendA")` | 真实抛异常，3 次调用后熔断，之后返回 503 |
| `/circuitbreaker/circuitBreakerWithFallbackMethod` | `@CircuitBreaker("backendB", fallbackMethod)` | 自定义 `RecordFailurePredicate`；`?fail=true` 稳定失败走兜底 |
| `/retry/backendA` | `@Retry("backendA", fallbackMethod)` | 3 次、间隔 3 秒 |
| `/timelimiter/backendB` | `@TimeLimiter("backendB", fallbackMethod)` | 2 秒超时，任务跑在专用有界线程池 `timeLimiterExecutor` 上 |

**Sentinel 侧**（profile `sentinel`）：

| 端点 | 规则 | 说明 |
| --- | --- | --- |
| `/hello/{name}` | QPS = 2 | 超过阈值走 `blockHandler`，**抛 `RateLimitedException` → 429 + `Retry-After`**（原来返回 200 + "系统繁忙"） |

## 4. 配置项

| 配置 | 位置 | 说明 |
| --- | --- | --- |
| `server.port` | `application.properties` | 8142 |
| `spring.profiles.active` | `application.properties` | 默认 `resilience4j` |
| `resilience4j.*.instances.*` | `application-resilience4j.yml` | 各策略的实例配置，见 README 第 5 节 |
| `spring.cloud.sentinel.transport.dashboard` | `application-sentinel.properties` | Sentinel 控制台地址，本地没起控制台不影响规则生效 |

## 5. 关键实现说明

**限流拒绝必须是 429。** 原代码没有任何异常映射，`RequestNotPermitted` 直接冒成 500。调用方看到 500 会误判"服务故障"，可能立刻重试加剧过载，或者上报自己的熔断器。`ResilienceExceptionHandler`：

| 异常 | 状态码 | 语义 |
| --- | --- | --- |
| `RequestNotPermitted` / `BulkheadFullException` / `RejectedExecutionException` | 429 | 你太快了，退避重试 |
| `RateLimitedException`（Sentinel `blockHandler` 抛） | 429 | 同上，退避秒数由异常自带 |
| `CallNotPermittedException` / `TimeoutException` | 503 | 依赖暂不可用 |
| 框架层 `NoResourceFound` / 405 / 415 / 406 | 404 / 405 / 415 / 406 | 由父类接住，但标题、`type`、`instance` 统一改写 |
| 其余 `Exception` | 500 | "服务内部错误"，不回显 message |

响应体用 RFC 7807 的 `ProblemDetail`，带 `retryAfterSeconds` 提示，**同时**在响应头写 `Retry-After: 1`。
只有 body 字段是不够的：按 HTTP 语义退避时长在头里，网关、SDK、Spring 自己的重试支持读的都是头。
线程池拒绝执行（`RejectedExecutionException`，过载）也归到 429，而不是让它冒成 500。

**这套 advice 必须继承 `ResponseEntityExceptionHandler`。** 只处理业务异常的 advice 不接 404/405/415/406，
它们会落到容器 `/error`，返回 `{"timestamp","status","error":"Not Found","trace":"…整条堆栈…","message":"No static resource api/nope."}`
——同一个服务两条错误形状，一条还带框架堆栈。继承之后父类接住这几类，本模块只覆写 `handleExceptionInternal`
把标题换成中文、补 `type=about:blank` 与 `instance`，另外显式写 `Content-Type: application/problem+json`。

**Sentinel 的 `blockHandler` 原来 "温柔地" 返回 200。** 注解方式下 `blockHandler` 返回什么，控制器就回什么：
`/hello/{name}` 被限流时 HTTP 状态仍是 <b>200</b>，body 是"系统繁忙，请稍后再试！"。网关、埋点、调用方全都记成成功，
被拦掉的流量在监控里不存在，和 resilience4j 那条链路的 429 也自相矛盾。现在 `blockHandler` 抛
`RateLimitedException`（`org.asura.web`），由同一个 advice 翻成 429 + `Retry-After`。

**字符串响应不能声称自己是 XML/JSON。** 默认的 `StringHttpMessageConverter` 把 `text/plain`、`text/html`、
`application/json`、`application/xml` 都算"能产出"，因为它只写字符串、不校验内容是否合法。于是
`Accept: application/xml` 打到返回 `String` 的端点会得到 `200` + `Content-Type: application/xml` + 一段
`limiter1 result`——声明与内容不符，任何按 XML 解析的客户端都会炸，而服务端日志一切正常。
`PlainTextContentNegotiationConfig` 把它的媒体类型收窄成 `text/plain`，这类请求现在明确回 406（带 `producible` 列表）。

**`backendA` 熔断配置原本被注释掉了。** controller 里 `@CircuitBreaker(name = "backendA")` 一直在用它，但 YAML 里 `instances` 只有 `backendB`。resilience4j 遇到未声明的实例名会**静默创建默认配置实例**（`minimumNumberOfCalls = 100`），于是"连打几次就该熔断"的示例永远不熔断，看起来一切正常。已补上 `backendA`：`slidingWindowSize: 5`、`minimumNumberOfCalls: 3`、`failureRateThreshold: 50`。

**单一启动类 + profile 切换。** 原来 sentinel 与 resilience4j 各有一个 `@SpringBootApplication`，都按 8080 默认端口启动；测试靠"测试类所在包向上找配置类"分别找到对方，属于靠包结构维系的隐式约定。现在只有一个 `org.asura.AsuraResilienceApplication`，profile 决定演示哪一套。

**`RecordFailurePredicate`。** 熔断器"什么算失败"由它决定：除 `BusinessException` 之外的异常都记为失败。判错会让熔断器要么永不打开、要么把正常业务拒绝也算进去，所以单独写了单元测试。

**fallback 里读的实例名写错了。** `circuitBreakerFallBack` 读的是 `circuitBreakerRegistry.circuitBreaker("circuitBreaker2")`，
`fallBackByRetry` 读的是 `retryRegistry.retry("bulkheadA")`——两个名字都不存在。Registry 的 `xxx(name)` 是
`computeIfAbsent` 语义：名字写错不会抛异常，而是用默认配置现场造一个"幽灵实例"。后果是日志里永远是
`CLOSED` / 指标全 0，看着像"熔断根本没触发"，而且这个实例会长期留在注册表里。已改成与注解一致的
`backendB` / `backendA`，单测用 `verify(registry).circuitBreaker("backendB")` 把名字钉住。

**熔断端点原来靠 `new Random()` 决定成败。** 同一个 URL 一会儿 `正常结果`、一会儿 500，既不能复现也没法断言
（测试只能退化成"失败次数在 0..40 之间"）。改成 `?fail=true` 显式触发，默认成功。同时 fallback 的签名从
`CallNotPermittedException` 放宽到 `Exception`——否则方法体自己抛的业务异常进不了兜底，看起来像"配了 fallback 没生效"。
注意 fallback 的参数列表必须与原方法一致（这里多一个 `boolean fail`），只能额外追加一个 `Throwable`。

**`@TimeLimiter` 的任务不该跑在公共 `ForkJoinPool` 上。** 原来 `CompletableFuture.supplyAsync(...)` 用默认池，
并行度只有"核数 - 1"，而任务要阻塞睡 3 秒：几个并发请求就能把 commonPool 占满，连带同 JVM 的 parallel stream、
其它 `supplyAsync` 一起排队。现在注入 `timeLimiterExecutor`（2 核心 / 8 最大 / 队列 64 / 满了拒绝），
fallback 用 `completedFuture` 直接返回，不再多排一次队。队列满被拒 → `RejectedExecutionException` → 429。

## 6. 实测结果

`curl` 连打 5 次 `/ratelimiter/limiter1`（阈值 3/秒）：

```
1 -> 200 limiter1 result
2 -> 200 limiter1 result
3 -> 200 limiter1 result
4 -> 429 {"detail":"请求过于频繁，请退避后重试","status":429,"title":"请求被限流","type":"about:blank","retryAfterSeconds":1}
5 -> 429 {"detail":"请求过于频繁，请退避后重试","status":429,"title":"请求被限流","type":"about:blank","retryAfterSeconds":1}
```

429 的响应头同时带 `Retry-After: 1`（`curl -i` 可见）；`POST /ratelimiter/limiter1` 直接 405，不消耗令牌。

连打 8 次 `/circuitbreaker/circuitBreakerNoFallbackMethod`（`minimumNumberOfCalls = 3`）：

```
1 -> 500   2 -> 500   3 -> 500
4 -> 503 {"detail":"依赖服务暂时不可用","status":503,"title":"依赖服务不可用","type":"about:blank"}
... 8 -> 503
```

信封的其它三个口子（都是实测的 `curl -i`）：

```
GET  /api/nope                                        -> 404 {"instance":"/api/nope","status":404,"title":"资源不存在","type":"about:blank"}
POST /ratelimiter/limiter1                            -> 405 {"detail":"该接口只支持 GET，收到 POST",…,"title":"请求方法不支持"} + Allow: GET
GET  /hello/rock  -H 'Accept: application/xml'        -> 406 {"detail":"客户端不接受服务端能产出的任何类型：text/plain/application/json/application/*+json",…}
GET  /hello/rock  （不带 Accept）                      -> 200 text/plain
```

Sentinel 侧 6 次连打 `/hello/{name}`（QPS = 2）：`200 429 429 429 429 429`，每次 429 都带 `Retry-After: 1`。
启动耗时 4.8 秒。

## 7. 测试

```bash
mvn -B -pl asura-resilience -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify   # 单元测试 43 条，约 9 秒
mvn -B -pl asura-resilience -am verify -Pintegration                                          # + 集成测试 18 条，不需要 Docker
```

**行 158/158 = 100%、方法 58/58、类 15/15、分支 19/24。**

原来剩下的 2 行是 `TimelimiterController` 的 `catch (InterruptedException)`，注释里写着"业务路径不可达"。
换成专用线程池之后它变得可达也可测：`shutdownNow()` 会中断工作线程，`future` 以 `RuntimeException` 结束，
`shutdownInterruptsTheRunningTask` 就是钉这条路径的。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `ResilienceExceptionHandlerTest` | 11 | 纯单元 | 限流/舱壁满/线程池拒绝/Sentinel → 429 + `Retry-After` 头、熔断/超时 → 503、未预期异常 → 500 不吐 message、404/405/415/406 的中文标题与 `instance` |
| `PlainTextContentNegotiationConfigTest` | 2 | 纯单元 | 字符串转换器只剩 `text/plain`（去掉 xml/json）、没有字符串转换器时不误伤其它转换器 |
| `RecordFailurePredicateTest` | 3 | 纯单元 | 业务异常不算失败、技术异常算失败、业务异常子类一并排除 |
| `TestServiceTest` | 3 | 纯单元 | Sentinel 业务方法成功路径、`blockHandler` **抛 `RateLimitedException`**（不再返回 200）、fallback 文案 |
| `RateLimiterControllerTest` | 3 | 纯单元 | 三个端点各自的文案、fallback 文案、**映射只有 GET**（HEAD/OPTIONS 不再占令牌） |
| `BulkheadControllerTest` | 2 | 纯单元 | 舱壁端点返回文案、fallback（private，反射调）文案 |
| `RetryControllerTest` | 2 | 纯单元 | 重试端点抛 `TimeoutException`、fallback 读的是 `backendA` 的指标 |
| `TimelimiterControllerTest` | 5 | 纯单元 | 正常分支睡满 3 秒给结果、fallback 立刻返回、`cancel` 只标记结果、**池被 `shutdownNow` 打断** |
| `CircuitbreakerControllerTest` | 4 | 纯单元 | 无 fallback 端点抛异常、`fail=false` 成功 / `fail=true` 稳定失败、fallback 读的是 `backendB` |
| `SentinelConfigTest` | 4 | 纯单元 | `sayHello` QPS=2、熔断异常数 2 / `timeWindow` 1（`int`）、`sentinelResourceAspect` Bean 非空 |
| `TestControllerTest` | 1 | 纯单元 | `/hello/{name}` 的参数透传 |
| `AsuraResilienceApplicationTest` | 1 | 纯单元 | 启动类 `main` 可被调用 |
| `TimeLimiterExecutorConfigTest` | 1 | 纯单元 | 池有界（2/8/64）、线程名带 `timelimiter-` 前缀 |
| `Resilience4jConfigIT` | 5 | 集成 | YAML 与 `*Registry` 的契约：限流阈值、熔断窗口与自定义判定器、舱壁、重试间隔、超时 |
| `ResilienceApiIT` | 5 | 集成 | 限流 429 + `Retry-After` 头、非 GET 405、熔断 503、`?fail=true` 全部走兜底、限流超限走 fallback |
| `SentinelFlowControlIT` | 3 | 集成 | 规则真的加载、单请求通过、10 并发里被拦的是 **429 + `Retry-After`**、没被拦的是真·问候 |
| `HttpEnvelopeIT` | 5 | 集成 | 裸 `HttpClient` 打真实端口：404/405/406/429/503 全是 problem+json、中文标题、`instance`，且不含堆栈/框架类名 |

**单测与 IT 的分工要说清**：五个演示 controller 的行为全靠注解 + 切面，直接 `new` 出来调用时
切面不在场——异常原样冒出、fallback 不触发。所以单测断的是"方法体自己干什么"，
"保护策略真的生效"只能由三个 IT 证。上一轮这里写着"按失败次数区间断言，别断言一定是兜底文案"——
那是随机成败逼出来的妥协；把随机换成 `?fail=true` 之后，IT 可以要求"6 次全部是兜底文案"，一条都不能是 500。

## 8. 踩过的坑

- **`TestRestTemplate` 要三个条件**：`spring-boot-resttestclient` + `spring-boot-restclient`（`TestRestTemplate` 内部用 `RestTemplateBuilder`，Boot 4 把两者拆成独立模块，只引前者会报 `NoClassDefFoundError: RestTemplateBuilder`）+ `@AutoConfigureTestRestTemplate` + `RANDOM_PORT`。
- **resilience4j 2.x 的 API 改名**：`getWaitDurationInOpenState()` → `getWaitIntervalFunctionInOpenState()`，`getRecordFailurePredicate()` → `getRecordExceptionPredicate()`，`RetryConfig.getWaitDuration()` 不再存在（`waitDuration` 填的是 `IntervalBiFunction`，`getIntervalFunction()` 返回 null）。
- **未声明的实例名不会报错**，而是静默用默认配置创建一个——配置与代码脱节时，只会在"该熔断却没熔断"的时候才暴露。
- **Sentinel 的规则是 JVM 级静态状态**（`FlowRuleManager`），多个测试类共享同一 JVM 时会互相影响；本模块只有一组 Sentinel 测试，所以不冲突。
- **`Thread.sleep` 等限流窗口刷新** 是不可靠的做法，本模块改成并发一次性打满阈值，行为确定且快。
- **`*Registry.xxx(name)` 不会因为名字不存在而报错**，它 `computeIfAbsent` 一个新实例。所以"日志里的指标全是 0"
  十有八九是名字写错，而不是保护策略没生效——fallback 里读指标时，名字必须与注解上的 `name` 一模一样。
- **fallback 的签名是硬约束**：参数要与原方法一致，最多再加一个 `Throwable`；写窄了（只接 `CallNotPermittedException`）
  就接不住方法体抛的业务异常，表现是"配了 fallback 却返回 500"。
- **`@RequestMapping` 不限方法 = 探活也吃限流令牌**：HEAD/OPTIONS 会命中方法体，监控每探一次就消耗一个配额。
  只读端点一律用 `@GetMapping`。
- **别在 `ForkJoinPool.commonPool()` 上跑阻塞任务**：并行度只有"核数 - 1"，一个 3 秒的 sleep 就能把整台 JVM
  的 parallel stream 拖住。要阻塞就用自己的有界池，线程名带上业务前缀，出问题 jstack 才看得懂。
- **`blockHandler` / `fallback` 的返回值就是 HTTP 响应**：注解方式下没有"例外通道"，`blockHandler` 返回字符串
  意味着被限流的请求照样 200。要拒绝就必须抛异常，由 advice 决定状态码。
- **`StringHttpMessageConverter` 声称能产出 `application/xml`**：它只写字符串、不校验内容。`Accept: application/xml`
  打返回 `String` 的端点会得到 `200` + `Content-Type: application/xml` + 一段纯文本。收窄媒体类型时**不能顺手加
  `MediaType.ALL` 兜底**：`isCompatibleWith` 是双向的，`*/*` 会让 xml 也"兼容"，等于什么都没改（第一版这么写，实测仍然 200）。
- **`TestRestTemplate` / `RestTemplate` 默认协商到 `application/json`**：读 `String.class` 会拿到带引号的 JSON 字符串
  （`"limiter3 result"`），读错误响应（`application/problem+json`）还可能直接抛
  "Error while extracting response"。IT 里要显式 `Accept: text/plain, application/problem+json` 并用 `byte[]` 解码。
