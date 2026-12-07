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
curl -i http://localhost:8080/limit/annotated
```

## 测试

```bash
mvn -pl asura-guava -am test
```

纯单元测试，不启动 Spring：注册表语义 3 条、切面行为 3 条、异常映射 1 条。
