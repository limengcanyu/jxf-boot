# asura-redis

Spring Data Redis 的生产级用法示例：注解缓存、cache-aside（防穿透 / 防击穿）、Lua 原子限流、
幂等控制、ZSET 排行榜、缓存失效广播。**每个类都是可以直接抄进业务代码的写法**，不是 API 罗列。

## 1. 目录结构

```
org.asura.redis
├── config
│   ├── AsuraRedisProperties     # key 前缀、TTL、重建锁参数、按 cache 名覆盖 TTL
│   └── RedisConfig              # RedisTemplate / RedisCacheManager / 缓存异常降级 / Pub/Sub 容器
├── domain/Order                 # 缓存对象（record，JSON 序列化无需 getter）
├── repository/OrderRepository   # 模拟数据库（带可配置延时，便于观察缓存效果）
├── service
│   ├── OrderQueryService        # @Cacheable / @CacheEvict 注解缓存
│   ├── CacheAsideService        # 手写 cache-aside：空值标记 + 互斥重建
│   ├── RateLimiterService       # Lua 固定窗口限流（多实例共享计数）
│   ├── IdempotencyService       # SET NX PX 幂等占位
│   ├── LeaderboardService       # ZSET 排行榜
│   └── CacheInvalidationPublisher
├── listener/CacheInvalidationListener  # 接收失效广播
└── web/RedisDemoController      # 所有场景的 HTTP 入口
```

## 2. 启动

```bash
docker run -d --name asura-redis -p 6379:6379 redis:7-alpine
mvn -pl asura-redis -am spring-boot:run
```

Redis 地址通过 `REDIS_HOST` / `REDIS_PORT` 环境变量覆盖，默认 `127.0.0.1:6379`。

## 3. 接口与场景

| 场景 | 命令 | 观察点 |
| :--- | :--- | :--- |
| 注解缓存 | `curl localhost:8091/redis/orders/O-1001` 连打两次 | `/orders/O-1001/load-count` 的 `loadCount` 只涨一次 |
| 主动失效 + 广播 | `curl -X POST localhost:8091/redis/orders/O-1001/evict` | 再查一次 `loadCount` +1 |
| 防穿透 | `curl localhost:8091/redis/cache-aside/orders/O-404` 连打两次 | 第二次 `loadedInThisRequest=0`，Redis 里多一个 `...:null` key |
| 防击穿 | 并发压同一个缺失 key | 只有一次回源，其它请求复用重建结果 |
| 限流 | `curl "localhost:8091/redis/rate-limit?name=demo&limit=3&windowSeconds=10"` 打 4 次 | 第 4 次 429，带 `Retry-After` |
| 幂等 | `curl -X POST -H "Idempotency-Key: k1" localhost:8091/redis/idempotency/orders` 连打两次 | 第一次 201，第二次 200 且订单号相同；并发时返回 409 |
| 排行榜 | `curl -X POST "localhost:8091/redis/leaderboard/daily/alice?score=30"` 后 `curl localhost:8091/redis/leaderboard/daily` | 按分数倒序，带名次 |

## 4. 关键设计说明

**key 规范统一走 `RedisKeys`**：`{prefix}:{namespace}:{id}[:{suffix}]`。前缀由 `asura.redis.key-prefix`
控制，多应用共用一个 db 时才不会互相覆盖。不要在业务里手拼字符串。

**序列化**：key 用 `String`（`redis-cli` 可直接读），value 用 `RedisSerializer.json()`（Spring Data Redis 4 的
Jackson 3 实现，带类型信息）。**不要用默认的 `JdkSerializationRedisSerializer`**：内容不可读、跨语言不可用，
且类结构一改就反序列化失败。

**TTL 分两档**：正常缓存走 `asura.redis.caches.<cacheName>`（未配置用 `default-ttl`）；
防穿透的空值标记走 `null-marker-ttl`（默认 60s），必须显著短于正常缓存，否则数据补上后仍读不到。

**防击穿用 SETNX 互斥 + 双检**：拿不到锁的线程只等待 `rebuild-wait-timeout`（默认 500ms），
超时后直接回源，而不是无限等待——宁可多打一次库，也不能把线程池耗死。

**限流必须用 Lua**：`INCR` 和 `EXPIRE` 分开写，中间宕机会留下永不过期的计数 key，等于永久封禁。
脚本见 `src/main/resources/lua/fixed_window.lua`。窗口至少要 1 毫秒：`Duration.toMillis()` 会把亚毫秒截断成 0，
而脚本里的 `PEXPIRE key 0` 直接把计数器删掉——每次请求都从 1 开始，限流看着在跑、其实一次都没拦住。

**时长类配置统一按"毫秒 > 0"校验**。`default-ttl`、`null-marker-ttl`、`rebuild-lock-ttl`、`caches.<name>`
以及幂等 TTL 都必须至少 1 毫秒：写 `0s` 在 Redis 侧会变成 `SET ... PX 0`（直接报 invalid expire time）
或者"写进去立刻过期"（表现为缓存永远不命中），两种报错都不指向 YAML 里那一行。校验放在 setter 上，
Spring 绑定配置时就会失败，异常消息里带属性名。

**key 前缀规则只有一份，在 `RedisKeys` 里**（去空白、去首尾冒号、拒绝空、拒绝空格）。
`AsuraRedisProperties.normalizedKeyPrefix()` 直接委托它，避免两处实现慢慢分叉——
分叉的后果是"配置能启动、key 却带着空格"，两个应用拼出看起来一样、实际不同的 key。

**缓存异常降级**：`LoggingCacheErrorHandler` 让 Redis 故障只记日志、回源兜底。默认实现会把异常抛给
调用方，Redis 抖动直接变接口 500。

**Pub/Sub 只是补充**：Redis Pub/Sub 是"至多一次"投递，实例断线或 Redis 重启会丢消息，
所以失效广播用于多实例一致性，**TTL 才是最终兜底**。

## 5. 测试

```bash
mvn -pl asura-redis -am test -Dtest='!*IT'                  # 单元测试 94 条，不连 Redis、不启容器
mvn -pl asura-redis -am test -Dtest='*IT'                   # 集成测试 17 条，Testcontainers 起 redis:7-alpine
mvn -pl asura-redis -am verify -Pcoverage -Dtest='!*IT'     # 单元覆盖率，行 341/341、分支 116/116、方法 90/90
```

单元测试全部用 mock（`StringRedisTemplate` / `RedisTemplate` / `ValueOperations`），
按"生产上会怎么错"组织，而不是按类：

| 测试类 | 条数 | 卡住的行为 |
| :--- | :--- | :--- |
| `RedisKeysTest` | 9 | key 前缀、命名空间、空值标记 key、频道名 |
| `AsuraRedisPropertiesTest` | 11 | 默认 TTL 30m、空值标记 60s、重建锁 5s、等待 500ms；前缀 null/空白/含空格拒绝；TTL 类配置小于 1ms 拒绝（含 `caches.order` 单条覆盖）；等待时长允许 0；频道不能空白 |
| `RedisConfigTest` | 5 | `RedisTemplate` 的 key/value 序列化、`StringRedisTemplate`、缓存管理器 |
| `CacheAsideServiceTest` | 11 | 命中不拿锁；未命中拿锁后双检；回源为空写 60s 空值标记；锁被占时等待复用、见空值标记即返回、超时降级、中断降级 |
| `IdempotencyServiceTest` | 8 | 首次 `tryBegin` 为 true；重复请求拿结果；未完成返回空；`release` 解 key；TTL 为 0/负/null 拒绝且不碰 Redis |
| `RateLimiterServiceTest` | 8 | 固定窗口计数、超限拒绝、`Retry-After` 至少 1 秒、不同 key 隔离、亚毫秒窗口拒绝（否则 `PEXPIRE 0` 让限流失效） |
| `LeaderboardServiceTest` | 8 | 加分/名次/前十、`trim` 负数保留名次拒绝（`removeRange(0,0)` 只删最低一条）、增量 NaN/Infinity 拒绝 |
| `CacheInvalidationPublisherTest` | 3 | 广播体里带 namespace + id |
| `CacheInvalidationListenerTest` | 4 | 收到消息逐条 `evict`、空消息忽略 |
| `OrderRepositoryTest` | 6 | 种子数据、缺失 id 返回 empty、回源计数、save 覆盖、延迟、中断抛错并保留标记 |
| `OrderQueryServiceTest` | 3 | 查不到抛 `OrderNotFoundException` |
| `RedisDemoControllerTest` | 16 | 404 而非 500；限流 429 + `Retry-After`；幂等 201/200/409；`markDone` 失败要释放 key |
| 启动类 | 2 | `main` 委托、`/hello` 写 3 秒 key |

集成测试继承 `org.asura.test.container.AbstractRedisIntegrationTest`，容器是 JVM 级单例，
Docker 不可用时自动跳过。覆盖：注解缓存命中/TTL/失效、空值标记、并发只回源一次、
限流配额与隔离、幂等重放、排行榜、广播失效。

> 跑完 IT 记得清容器：`docker rm -f $(docker ps -a --filter "label=org.testcontainers=true" --format "{{.ID}}")`。
> 只清带 testcontainers 标签的，别碰自己的 `yc-*` / `yichen-*`。

## 6. 上生产前请自查

- 集群模式（Cluster）下，Lua 脚本里的多个 key 必须在同一个 slot，否则报 `CROSSSLOT`；本模块脚本只用一个 key，安全。
- 禁止 `KEYS *`，遍历用 `SCAN`；`hgetall` 大 hash、`smembers` 大 set 都是慢查询来源。
- 缓存对象要控制大小（建议 < 10KB），大对象考虑拆分或换本地缓存。
- `RedisTemplate` 是线程安全的，可以单例复用；`RedisConnection` 不要跨线程持有。
- 密码/SSL 通过 `spring.data.redis.password`、`spring.data.redis.ssl.enabled` 配置，不要写进代码。