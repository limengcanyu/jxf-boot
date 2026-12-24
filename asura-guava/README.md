# asura-guava

Guava 的两个生产常用点：本地限流 + 并发容器。模块只依赖 `guava` 与 `spring-boot-starter-aspectj`。

## 限流

两种写法：

| 方式 | 适用场景 | 特点 |
| --- | --- | --- |
| 手写 `RateLimiter.tryAcquire(timeout)` | 单个接口的临时保护 | 直观，但要自己在拒绝分支抛异常 |
| `@GuavaLimiter` 注解 | 多个接口、不同速率 | 切面统一处理，拒绝时返回 429 |

```java
@GetMapping("/annotated")
@GuavaLimiter(key = "limit-annotated", permitsPerSecond = 2, timeout = 500, msg = "当前排队人数较多，请稍后再试！")
public String annotated() {
    return "ok";
}
```

- `key` 是限流维度的唯一键，同一个 key 共用一个令牌桶；不写则按 `类名#方法名` 生成，不会互相影响。
- `timeout` 是等令牌的最长时间，`0` 表示不等待、拿不到立刻拒绝。
- 拒绝时抛 `RateLimitExceededException`，由 `RateLimitExceptionHandler` 统一转成 `429` + `Retry-After`，响应体是 problem+json（`title` 固定「请求被限流」，业务 `msg` 落在 `detail`）。
- **两条链路对"被拒"必须是同一个语义**：手写示例原来 `return "当前排队人数较多，请稍后再试！"`（HTTP 200），
  与注解链路的 429 自相矛盾，网关、埋点、调用方全记成成功（40 并发实测：38 个 200）。现在它同样抛异常。
- `Retry-After` 不是写死的 1 秒：按 `ceil(1 / permitsPerSecond)` 算，最少 1。0.5 个/秒的桶告诉调用方"1 秒后再来"，
  等于让他白跑一趟——只有速率和退避时间对上，重试才有意义。
- 参数在**启动时**校验：`GuavaLimiterValidator` 实现了 `SmartInitializingSingleton`，扫一遍所有 `@RestController`，
  `permitsPerSecond <= 0` 或 `timeout < 0` 直接让容器起不来。不校验的话，`permitsPerSecond = 0` 要等第一波流量
  走到 `RateLimiter.create(0)` 才抛 `IllegalArgumentException`，HTTP 层看到的是 500，像服务有 bug 而不是注解配错。

### 注解写在实现类上时，JDK 代理会「看不见」

切面原来直接用 `((MethodSignature) joinPoint.getSignature()).getMethod()`。CGLIB 代理下拿到的是目标类方法，注解能读到；
但一旦有了接口（JDK 动态代理，或 `@EnableAspectJAutoProxy(proxyTargetClass = false)`），拿到的是**接口方法**，
注解在实现类上 → `getAnnotation` 返回 null → 切面直接 `proceed()`，**静默不限流**。
现在先走 `AopUtils.getMostSpecificMethod(method, target.getClass())`，把方法解析到实现类再读注解。

`GuavaRateLimiterRegistry` 用 `computeIfAbsent` 建桶。不要写成 `containsKey` + `put`：并发首次请求会建出两个桶，实际放行速率翻倍。

### 错误信封：404 / 405 / 406 / 415 也走同一套

`RateLimitExceptionHandler` 继承 `ResponseEntityExceptionHandler`（`@Order(HIGHEST_PRECEDENCE)`），
否则框架层的 404/405/415/406 会落到容器 `/error`，返回 `{"timestamp","error":"Not Found","trace":"…整条堆栈…"}`——
同一个服务的错误响应出现两种形状。本模块只覆写 `handleExceptionInternal`：标题换成中文表
（`资源不存在` / `请求方法不支持` / `响应类型不可接受` / `请求体类型不支持`）、补 `type=about:blank` 与 `instance`、
显式写 `Content-Type: application/problem+json`，405/415/406 的 detail 说清"支持什么、收到什么"；
未预期异常兜底 500「服务内部错误」，不回显 message。

`PlainTextContentNegotiationConfig` 把 `StringHttpMessageConverter` 的媒体类型收窄成 `text/plain`：
默认它声称能产出 `application/xml`/`application/json`，于是 `Accept: application/xml` 打 `/limit/manual`
会得到 `200` + `Content-Type: application/xml` + `请求成功`——声明与内容不符。收窄后是 406（带 `producible` 列表）。
**收窄时不能加 `MediaType.ALL` 兜底**：`isCompatibleWith` 双向，通配会让 xml 也"兼容"，等于没改。

## 边界

令牌桶在**单机内存**里。多实例部署时每个实例各算各的，集群总速率 = 实例数 × 单机速率。需要全局限流请用 Redis + Lua（见 `asura-redis`）。

## 运行

```bash
mvn -pl asura-guava -am spring-boot:run
curl -i http://localhost:8188/limit/annotated
```

## 测试

```bash
mvn -pl asura-guava -am verify -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false   # 31 条单元，不起 Spring
mvn -pl asura-guava -am verify -Pintegration                                          # + 6 条集成（MockMvc + 真端口）
```

31 条单元 + 6 条集成，单测行覆盖 **121/121 = 100%**（方法 34/34、类 8/8、分支 30/36）：

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `GuavaRateLimiterRegistryTest` | 3 | 同 key 复用桶、不同 key 独立、二次传不同速率不改已建桶 |
| `GuavaLimiterAopTest` | 6 | 放行、拒绝（消息取注解 `msg`）、key 缺省按 `类名#方法名`、无注解时直通且不建桶、接口签名下仍能读到实现类注解、`Retry-After` 与速率对得上（0.5/s → 2 秒） |
| `GuavaLimiterControllerTest` | 3 | 手写限流的放行/拒绝两条路（拒绝是**抛异常**，不是返回 200 文案）、注解方法体本身只返回 ok |
| `RateLimitExceptionHandlerTest` | 7 | 429 + `Retry-After` + problem+json（业务文案落 detail、带 `type`/`instance`/`retryAfterSeconds`）；未预期异常 → 500 不吐 message；404/405/415/406 的中文标题、`Allow` 保留、detail 说清支持/收到的类型 |
| `PlainTextContentNegotiationConfigTest` | 2 | 字符串转换器只剩 `text/plain`（不含 xml/json）；没有字符串转换器时不误伤其它转换器 |
| `GuavaLimiterValidatorTest` | 5 | 启动时自动扫 `@RestController`；参数合法放行、无注解方法跳过；`permitsPerSecond = 0` / `timeout < 0` 让启动失败并指出方法名 |
| `AsuraGuavaApplicationTest` | 3 | 注解齐全、构造器无副作用、`main` 原样委托 |
| `GuavaLimitFlowIT` | 2 | 注解接口打满后 HTTP 层真的是 429（异常能穿过 AOP 代理被 advice 接住）、手写链路**并发打满后也是 429** |
| `HttpEnvelopeIT` | 4 | 裸 `HttpClient` 打真实端口：404/405/406/429（两条链路同一个信封）全是 problem+json、中文标题、`instance`，且不含堆栈/框架类名 |

**这里有个专门的坑**：想断言"被限流"时，别用"连着打几次总会打空"这种写法。手写示例是 2 个/秒、
每次最多等 500ms，而令牌再生周期恰好也是 500ms——连打十几次都会等到令牌，拒绝分支永远进不去。
（这一轮又踩了一次：把"永远 200"改成"必须有 429"之后，串行连打 20 次仍然全过——因为等待时间刚好覆盖再生周期。
手写链路只能**并发**打：20 并发下 3~4 个 200、其余 429。）
单测里直接换一个 `RateLimiter.create(0.0001)` 的实例（先空取一次用掉 Guava 给第一个请求的"白给令牌"），
确定性地造出"桶干涸"；IT 里则用"最多 N 次、一旦 429 就停、期间每次断言 200"的写法，不依赖机器速度。
