# asura-resilience

Spring Boot 4 下的**服务保护**示例模块，同时演示两套主流方案：**resilience4j**（进程内、基于注解、配置驱动）与 **Sentinel**（阿里系、规则动态、控制台监控）。

## 1. 这个模块解决什么问题

- 限流、舱壁、熔断、重试、超时这五种保护策略在代码里怎么落地，配置写在哪里；
- 被保护策略拒绝时，HTTP 层应该返回什么状态码（这块最容易做错：原代码全部返回 500）；
- resilience4j 的 YAML 配置与运行时 `*Registry` 之间的对应关系（配置写错了很难发现）。

## 2. 快速启动

```bash
mvn -pl asura-resilience -am clean package -DskipTests=true
java -jar asura-resilience/target/asura-resilience-1.3.0-SNAPSHOT.jar
```

默认 profile 是 `resilience4j`，端口 **8142**（8080 归 `asura-admin`）。切到 Sentinel：

```bash
java -jar asura-resilience/target/asura-resilience-1.3.0-SNAPSHOT.jar --spring.profiles.active=sentinel
```

## 3. 端点清单

**resilience4j 侧**（profile `resilience4j`）：

| 端点 | 保护策略 | 说明 |
| --- | --- | --- |
| `/ratelimiter/limiter1` | `@RateLimiter("backendA")` | 3 次/秒，超限返回 429 |
| `/ratelimiter/limiter2` | `@RateLimiter("backendB")` | 1 次/10 秒，等待 3 秒后仍无令牌则拒绝 |
| `/ratelimiter/limiter3` | `@RateLimiter("backendC", fallbackMethod)` | 3 次/10 秒，超限走 fallback 返回兜底文案 |
| `/bulkhead` | `@Bulkhead("bulkheadA", fallbackMethod)` | 并发 3，超限走 fallback |
| `/circuitbreaker/circuitBreakerNoFallbackMethod` | `@CircuitBreaker("backendA")` | 真实抛异常，3 次调用后熔断，之后返回 503 |
| `/circuitbreaker/circuitBreakerWithFallbackMethod` | `@CircuitBreaker("backendB", fallbackMethod)` | 自定义 `RecordFailurePredicate` |
| `/retry/backendA` | `@Retry("backendA", fallbackMethod)` | 3 次、间隔 3 秒 |
| `/timelimiter/backendB` | `@TimeLimiter("backendB", fallbackMethod)` | 2 秒超时 |

**Sentinel 侧**（profile `sentinel`）：

| 端点 | 规则 | 说明 |
| --- | --- | --- |
| `/hello/{name}` | QPS = 2 | 超过阈值走 `blockHandler`，返回"系统繁忙" |

## 4. 配置项

| 配置 | 位置 | 说明 |
| --- | --- | --- |
| `server.port` | `application.properties` | 8142 |
| `spring.profiles.active` | `application.properties` | 默认 `resilience4j` |
| `resilience4j.*.instances.*` | `application-resilience4j.yml` | 各策略的实例配置，见 README 第 5 节 |
| `spring.cloud.sentinel.transport.dashboard` | `application-sentinel.properties` | Sentinel 控制台地址，本地没起控制台不影响规则生效 |

## 5. 关键实现说明

**限流拒绝必须是 429。** 原代码没有任何异常映射，`RequestNotPermitted` 直接冒成 500。调用方看到 500 会误判"服务故障"，可能立刻重试加剧过载，或者上报自己的熔断器。新增 `ResilienceExceptionHandler`：

| 异常 | 状态码 | 语义 |
| --- | --- | --- |
| `RequestNotPermitted` / `BulkheadFullException` | 429 | 你太快了，退避重试 |
| `CallNotPermittedException` / `TimeoutException` | 503 | 依赖暂不可用 |

响应体用 RFC 7807 的 `ProblemDetail`，带 `retryAfterSeconds` 提示。

**`backendA` 熔断配置原本被注释掉了。** controller 里 `@CircuitBreaker(name = "backendA")` 一直在用它，但 YAML 里 `instances` 只有 `backendB`。resilience4j 遇到未声明的实例名会**静默创建默认配置实例**（`minimumNumberOfCalls = 100`），于是"连打几次就该熔断"的示例永远不熔断，看起来一切正常。已补上 `backendA`：`slidingWindowSize: 5`、`minimumNumberOfCalls: 3`、`failureRateThreshold: 50`。

**单一启动类 + profile 切换。** 原来 sentinel 与 resilience4j 各有一个 `@SpringBootApplication`，都按 8080 默认端口启动；测试靠"测试类所在包向上找配置类"分别找到对方，属于靠包结构维系的隐式约定。现在只有一个 `org.asura.AsuraResilienceApplication`，profile 决定演示哪一套。

**`RecordFailurePredicate`。** 熔断器"什么算失败"由它决定：除 `BusinessException` 之外的异常都记为失败。判错会让熔断器要么永不打开、要么把正常业务拒绝也算进去，所以单独写了单元测试。

## 6. 实测结果

`curl` 连打 5 次 `/ratelimiter/limiter1`（阈值 3/秒）：

```
1 -> 200 limiter1 result
2 -> 200 limiter1 result
3 -> 200 limiter1 result
4 -> 429 {"detail":"请求过于频繁，请退避后重试","status":429,"title":"Too Many Requests"}
5 -> 429 {"detail":"请求过于频繁，请退避后重试","status":429,"title":"Too Many Requests"}
```

连打 8 次 `/circuitbreaker/circuitBreakerNoFallbackMethod`（`minimumNumberOfCalls = 3`）：

```
1 -> 500   2 -> 500   3 -> 500
4 -> 503 {"detail":"依赖服务暂时不可用","status":503,"title":"Service Unavailable"}
... 8 -> 503
```

启动耗时 5.17 秒。

## 7. 测试

```bash
mvn -B -pl asura-resilience -am test                  # 29 条纯单元，约 5 秒
mvn -B -pl asura-resilience -am test -Dtest='*IT'     # 11 条集成，不需要 Docker
```

**行覆盖 100/102 = 98.04%。** 剩 2 行是 `TimelimiterController` 里的 `catch (InterruptedException)`，
`CompletableFuture.cancel(true)` 并不中断供给线程，业务路径上不可达，不列入目标。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `ResilienceExceptionHandlerTest` | 4 | 纯单元 | 限流/舱壁满 → 429、熔断/超时 → 503、`ProblemDetail` 的 `retryAfterSeconds`、未知异常不接管 |
| `RecordFailurePredicateTest` | 3 | 纯单元 | 业务异常不算失败、技术异常算失败、业务异常子类一并排除 |
| `TestServiceTest` | 3 | 纯单元 | Sentinel 业务方法的成功路径、参数拼装、异常透传 |
| `RateLimiterControllerTest` | 2 | 纯单元 | 三个限流端点的方法体返回文案与"占号"行为 |
| `BulkheadControllerTest` | 2 | 纯单元 | 舱壁端点返回文案、fallback（private，反射调）文案 |
| `RetryControllerTest` | 2 | 纯单元 | 重试端点最终成功/最终失败的返回值 |
| `TimelimiterControllerTest` | 4 | 纯单元 | 正常分支睡满 3 秒给结果、fallback 立刻返回、`cancel` 只标记结果不中断线程 |
| `CircuitbreakerControllerTest` | 3 | 纯单元 | 无 fallback 端点抛异常、fallback 文案、带 fallback 端点"只有正常结果"（无切面时异常直接冒） |
| `SentinelConfigTest` | 4 | 纯单元 | `sayHello` QPS=2、熔断异常数 2 / `timeWindow` 1（`int`）、`sentinelResourceAspect` Bean 非空 |
| `TestControllerTest` | 1 | 纯单元 | `/hello/{name}` 的参数透传 |
| `AsuraResilienceApplicationTest` | 1 | 纯单元 | 启动类 `main` 可被调用 |
| `Resilience4jConfigIT` | 5 | 集成 | YAML 与 `*Registry` 的契约：限流阈值、熔断窗口与自定义判定器、舱壁、重试间隔、超时 |
| `ResilienceApiIT` | 3 | 集成 | 限流 429、熔断 503、带 fallback 的端点返回兜底文案 |
| `SentinelFlowControlIT` | 3 | 集成 | 规则真的加载、单请求通过、10 并发至少 1 个被 blockHandler 拦下 |

**单测与 IT 的分工要说清**：五个演示 controller 的行为全靠注解 + 切面，直接 `new` 出来调用时
切面不在场——异常原样冒出、fallback 不触发。所以单测断的是"方法体自己干什么"，
"保护策略真的生效"只能由三个 IT 证。写测试时按"结果只可能是正常结果 + 失败次数区间"来断言，
不要断言"一定是兜底文案"，否则每轮随机红。

## 8. 踩过的坑

- **`TestRestTemplate` 要三个条件**：`spring-boot-resttestclient` + `spring-boot-restclient`（`TestRestTemplate` 内部用 `RestTemplateBuilder`，Boot 4 把两者拆成独立模块，只引前者会报 `NoClassDefFoundError: RestTemplateBuilder`）+ `@AutoConfigureTestRestTemplate` + `RANDOM_PORT`。
- **resilience4j 2.x 的 API 改名**：`getWaitDurationInOpenState()` → `getWaitIntervalFunctionInOpenState()`，`getRecordFailurePredicate()` → `getRecordExceptionPredicate()`，`RetryConfig.getWaitDuration()` 不再存在（`waitDuration` 填的是 `IntervalBiFunction`，`getIntervalFunction()` 返回 null）。
- **未声明的实例名不会报错**，而是静默用默认配置创建一个——配置与代码脱节时，只会在"该熔断却没熔断"的时候才暴露。
- **Sentinel 的规则是 JVM 级静态状态**（`FlowRuleManager`），多个测试类共享同一 JVM 时会互相影响；本模块只有一组 Sentinel 测试，所以不冲突。
- **`Thread.sleep` 等限流窗口刷新** 是不可靠的做法，本模块改成并发一次性打满阈值，行为确定且快。
