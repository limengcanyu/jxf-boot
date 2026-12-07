# asura-caffeine

本地缓存：按缓存空间独立配置策略，注解与原生 API 两种用法，带监控。

## 结构

| 类 | 职责 |
| --- | --- |
| `config/CaffeineCacheProperties` | `caffeine.cache.configs.<name>` 绑定，时间用 `Duration` |
| `config/CaffeineCacheConfig` | 逐个构建 `CaffeineCache`，交给 `SimpleCacheManager` |
| `service/BizDataServiceImpl` | `@Cacheable` / `@CachePut` / `@CacheEvict` + 手动操作 |
| `service/UserCacheService` | 原生 `Cache#get(key, loader)`，演示单飞 |
| `web/CacheMonitorController` | `GET /api/monitor/caches` 输出命中率等指标 |

## 配置

```yaml
caffeine:
  cache:
    configs:
      userCache:
        maximum-size: 5000
        expire-after-write: 1m
        record-stats: true
      goodsCache:
        maximum-size: 10000
        expire-after-access: 60m
```

时间直接写 `1m` / `24h`，由 Boot 的 `Duration` 转换器解析，不要自己写字符串解析——原实现里那个手写解析器只认单字符单位，`ms`、`1h30m` 都会算错或直接抛异常。

## 六个要点

1. **每个缓存空间单独建 `CaffeineCache`**。`CaffeineCacheManager` 默认给所有空间套同一个策略，用户缓存和字典缓存不可能用同样的容量和过期时间。
2. **`@Cacheable` 只对代理调用生效**。同类内部方法互调不走缓存，这是"注解没生效"的第一原因。
3. **`cache.get(key, loader)` 自带单飞**：并发未命中同一个 key 时只有一个线程回源，其余等结果。不要自己在外面加锁，也不要写 `if (cache.get(k)==null) { load(); put(); }`——那就是缓存击穿。
4. **移除监听不要打 value**。原实现在 INFO 级别打印整个对象，过期高峰会把日志打爆；这里只记 key 和 `RemovalCause`，级别降到 DEBUG。
5. **`allowNullValues=false` 时不要 `put(key, null)`**，Caffeine 会抛 NPE。用 `@Cacheable(unless = "#result == null")` 挡住空结果。
6. **命中率要能看见**。`/api/monitor/caches` 输出 `hitRate`、`requestCount`、`evictionCount`、`estimatedSize`，掉到 90% 以下通常说明 key 粒度或过期时间有问题。

`refreshAfterWrite` 在 Spring 的 `CaffeineCache` 上不可用（需要 `LoadingCache`），配置了也不会生效，这里没有暴露这个开关。

## 运行

```bash
mvn -pl asura-caffeine -am spring-boot:run

curl http://localhost:8080/api/users/1        # 第一次回源
curl http://localhost:8080/api/users/1        # 第二次走缓存
curl http://localhost:8080/api/monitor/caches # 命中率
curl -X DELETE http://localhost:8080/api/users/1
```

## 边界

本地缓存只在单实例内有效，多实例之间不一致，也没有跨节点失效通知。需要集群一致就上 Redis（见 `asura-redis`），本地缓存只做「Redis + Caffeine」两层里的第一层。

## 测试

```bash
mvn -pl asura-caffeine -am test                 # 5 条纯单元
mvn -pl asura-caffeine -am verify -Pintegration # 3 条容器测试（注解式缓存）
```

- 单元：按配置建缓存、配置缺失启动失败、二次命中、并发单飞、驱逐后重载；
- 集成：`@Cacheable` 二次不打库、`@CachePut` 覆盖、`@CacheEvict` 清除。
