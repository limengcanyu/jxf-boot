# asura-guava

Guava 的两个生产常用点：本地限流 + 并发容器。模块只依赖 `guava` 与 `spring-boot-starter-aspectj`。

## 限流

两种写法：

| 方式 | 适用场景 | 特点 |
| --- | --- | --- |
| 手写 `RateLimiter.tryAcquire(timeout)` | 单个接口的临时保护 | 直观，但要自己写降级分支 |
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
- 拒绝时抛 `RateLimitExceededException`，由 `RateLimitExceptionHandler` 统一转成 `429` + `Retry-After`，响应体 `{"code":429,"message":"..."}`。

`GuavaRateLimiterRegistry` 用 `computeIfAbsent` 建桶。不要写成 `containsKey` + `put`：并发首次请求会建出两个桶，实际放行速率翻倍。

## 边界

令牌桶在**单机内存**里。多实例部署时每个实例各算各的，集群总速率 = 实例数 × 单机速率。需要全局限流请用 Redis + Lua（见 `asura-redis`）。

## 运行

```bash
mvn -pl asura-guava -am spring-boot:run
curl -i http://localhost:8188/limit/annotated
```

## 测试

```bash
mvn -pl asura-guava -am test                              # 单元测试，不起 Spring
mvn -pl asura-guava -am test -Dtest='*IT'                 # 集成测试，MockMvc 真走切面
```

14 条单元 + 2 条集成，单测行覆盖 **43/43 = 100%**（分支 8/8）：

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `GuavaRateLimiterRegistryTest` | 3 | 同 key 复用桶、不同 key 独立、二次传不同速率不改已建桶 |
| `GuavaLimiterAopTest` | 4 | 放行、拒绝（消息取注解 `msg`）、key 缺省按 `类名#方法名`、无注解时直通且不建桶 |
| `GuavaLimiterControllerTest` | 3 | 手写限流的放行/降级两条路、注解方法体本身只返回 ok |
| `RateLimitExceptionHandlerTest` | 1 | 429 + `Retry-After` + 统一 JSON 体 |
| `AsuraGuavaApplicationTest` | 3 | 注解齐全、构造器无副作用、`main` 原样委托 |
| `GuavaLimitFlowIT` | 2 | 注解接口打满后 HTTP 层真的是 429（异常能穿过 AOP 代理被 advice 接住）、手写限流接口恒 200 |

**这里有个专门的坑**：想断言"被限流"时，别用"连着打几次总会打空"这种写法。手写示例是 2 个/秒、
每次最多等 500ms，而令牌再生周期恰好也是 500ms——连打十几次都会等到令牌，拒绝分支永远进不去。
单测里直接换一个 `RateLimiter.create(0.0001)` 的实例（先空取一次用掉 Guava 给第一个请求的"白给令牌"），
确定性地造出"桶干涸"；IT 里则用"最多 N 次、一旦 429 就停、期间每次断言 200"的写法，不依赖机器速度。
