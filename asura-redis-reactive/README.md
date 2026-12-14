# asura-redis-reactive

响应式 Redis 访问范例：一套"登录会话 + 活跃榜 + 资料缓存"的服务，演示 `ReactiveRedisTemplate`
在真实用法下与命令式版本的差别，以及 Spring Data Redis 4 的几处破坏性变更。

端口 `8131`。与 `asura-redis` 的分工：那个是命令式栈（`RedisTemplate` + `@Cacheable` + 阻塞 `CacheManager`），
这个是 WebFlux 栈（`ReactiveRedisTemplate` + `Mono`/`Flux` + 全链路不阻塞）。

## 1. 演示什么

| 能力 | 结构 | 看哪里 |
| --- | --- | --- |
| 会话读写 | Hash（`HSET`/`HGETALL`/`TTL`） | `SessionService` |
| 活跃榜 | ZSet（`ZINCRBY`/`ZREVRANGE WITHSCORES`） | `RankingService` |
| 资料缓存 Cache-Aside | Value（JSON） | `ProfileService` |
| 有顺序依赖的写操作 | `then` 串行，不是 `flatMap` | `SessionService#login` |
| 多次往返合并成一次等待 | `Mono.zip` | `SessionService#stats` |
| 结果天然流式 | `Flux<String>` 直接出接口 | `SessionService#onlineUserIds` |
| 阻塞回源隔离 | `subscribeOn(boundedElastic())` | `ProfileService#loadSlowly` |

同一个 `RedisSerializationContext` 上四个槽位（key/value/hashKey/hashValue）必须一次设齐，
这是仓库里 `asura-redis-reactive` 之前跑不起来的根因，详见第 6 节。

## 2. 目录结构

```
asura-redis-reactive
├── config/
│   ├── RedisReactiveConfig        序列化上下文四件套（不注册阻塞 CacheManager）
│   └── SessionProperties          key 前缀、会话 TTL、排行榜容量
├── domain/
│   ├── UserSession                会话，落 Hash；含 toHash/fromHash
│   ├── UserProfile                资料，整体存 JSON
│   ├── RankingEntry               排行榜条目
│   └── SessionStats               一次聚合出来的三个指标
├── service/
│   ├── SessionService             Hash 读写 + TTL + 排行榜加减分
│   ├── RankingService             ZSet 前 N 名
│   └── ProfileService             Value 缓存旁路
├── SessionKeys                    key 的唯一构造点（模块根，跨包共用）
├── exception/SessionNotFoundException
└── web/
    ├── SessionController          登录/查/登出/在线列表/原始 Hash/统计
    ├── RankingController          排行榜、单人分数、资料缓存、缓存失效
    ├── ApiExceptionHandler        ProblemDetail，404/400
    └── dto/                       五个出参 + 一个入参
```

## 3. 启动

需要 Redis。本地用 Docker 起一个专用实例（别占用别人已经在用的 6379）：

```bash
docker run -d --name asura-redis-reactive -p 6380:6379 redis:7-alpine

mvn -B -pl asura-redis-reactive -am -DskipTests=true clean package
java -jar asura-redis-reactive/target/asura-redis-reactive-1.3.0-SNAPSHOT.jar
```

连接参数走环境变量：`REDIS_HOST` / `REDIS_PORT`，默认 `localhost:6380`。

## 4. 接口

```bash
# 登录：写 Hash + 设 TTL + 排行榜 +1
curl -s -X POST localhost:8131/api/sessions -H 'Content-Type: application/json' \
  -d '{"userId":"u1","username":"zhangsan","ip":"10.0.0.1"}'
# {"userId":"u1","username":"zhangsan","ip":"10.0.0.1","loginAtEpochMilli":1796816954070}  [201]

# 读会话
curl -s localhost:8131/api/sessions/u1

# 原始 Hash —— 看 JSON 序列化之后每个字段真正存了什么
curl -s localhost:8131/api/sessions/u1/raw
# {"ip":"10.0.0.1","loginAt":1796816954070,"username":"zhangsan"}

# 在线用户（裸 userId，不带 key 前缀）
curl -s localhost:8131/api/sessions
# u1

# 排行榜
curl -s "localhost:8131/api/ranking?top=5"
# [{"rank":1,"userId":"u1","score":1.0}]

# 单人分数
curl -s localhost:8131/api/ranking/u1

# 资料（首次回源并写回缓存，第二次直接命中）
curl -s localhost:8131/api/users/u1
# {"userId":"u1","username":"user-u1","email":"u1@asura.local","department":"平台组"}

# 主动失效
curl -s -X DELETE localhost:8131/api/users/u1/cache -w "%{http_code}\n"

# 统计（三个往返一次拿）
curl -s localhost:8131/api/sessions/stats
# {"sessionCount":1,"rankingSize":1,"ttlSeconds":-1}

# 登出
curl -s -X DELETE localhost:8131/api/sessions/u1 -w "%{http_code}\n"   # 204
```

`ttlSeconds` 沿用 Redis 自己的语义：`-1` 永不过期，`-2` key 不存在。

## 5. 关键写法

**四个序列化槽位必须一次设齐。** 这是最容易漏、也最难在编译期发现的一处：

```java
RedisSerializationContext.<String, Object>newSerializationContext(keySerializer)
        .value(valueSerializer)
        .hashKey(keySerializer)      // 漏了 → 写 Hash 时报 Cannot serialize value ...
        .hashValue(valueSerializer)  // 漏了 → 同上
        .build();
```

**有顺序依赖的写操作用 `then`，不要用 `flatMap`。** `putAll` → `expire` → `ZINCRBY` 这三步，
`expire` 的前提是 key 已存在；写成 `flatMap` 会因为并发而让 `expire` 早于 `putAll` 落地，
结果是 key 没有过期时间——不会报错，只会悄悄漏。

**`switchIfEmpty` 里的回源要包 `Mono.defer`。**

```java
template.opsForValue().get(key)
        .switchIfEmpty(Mono.defer(() -> loadFromDb(userId)   // 不 defer 的话，组装阶段就查库了
                .flatMap(profile -> template.opsForValue().set(key, profile, ttl).thenReturn(profile))));
```

**`Mono.zip` 是响应式最便宜的优化。** 命令式里连写三次 `redisTemplate.xxx()` 就是三次串行 RTT；
`zip` 之后总耗时等于最慢的那次。`/api/sessions/stats` 就靠它一次拿三个指标。

**不要在 WebFlux 应用里注册基于 `RedisConnectionFactory` 的 `CacheManager`。**
`RedisCacheWriter` 是阻塞实现，把它放进响应式上下文，等于给 event loop 留了一个可以被阻塞的入口。
要缓存就用 `ReactiveRedisCacheManager`，或者像 `asura-redis` 那样整套走命令式栈。

**`PUT`/`POST` 的 `bodyValue(String)` 不会自动带 `Content-Type`。** 集成测试里用
`bodyValue("{\"username\":\"x\"}")` 发请求，服务端直接回 **415 而不是 400**——先撞在媒体类型协商上，
校验逻辑根本没执行。要么 `.contentType(MediaType.APPLICATION_JSON)`，要么直接传对象。

## 6. 实测踩过的坑

**① 原模块的启动故障：`Cannot serialize value of type java.lang.Long without a serializer`。**
`RedisSerializationContext` 只设了 `key` 和 `value`，`hashKey`/`hashValue` 是 null。
编译期完全正常，只有真对 Redis 发一次 `HSET` 才炸，栈顶在
`DefaultReactiveHashOperations.rawHashValue`。顺带更正一条旧记录：网上常见的
`HashKey SerializationPair must not be null` 在 Spring Data Redis 4.2 上已经不是这句了，
实际抛出的是上面这条——照旧消息去搜会搜不到。

**② `opsForHash().entries()` 的返回类型变了。** Spring Data Redis 4 里它是
`Flux<Map.Entry<HK,HV>>`，不再是 `Mono<Map<HK,HV>>`。原来"判空用 `filter` 而不用 `switchIfEmpty`"
的经验直接失效：空 key 现在是空 Flux，`switchIfEmpty` 又能用了。需要整体时用
`collectMap(Map.Entry::getKey, Map.Entry::getValue)` 收拢，别在每个调用点各收一次。

**③ 另外四处 4.x 签名变化**，都是编译期就能撞上、但文档不好找的：
`reverseRangeWithScores(key, Range<Long>)` 取代 `(key, start, end)`；
`ZSet` 基数方法叫 `size(key)` 不是 `zCard(key)`；
`delete(...)` 返回 `Mono<Long>` 不是 `Mono<Boolean>`；
`getExpire(key)` 返回 `Mono<Duration>` 不是秒数，且**永不过期时给的是 `Duration.ZERO`**
（`toSeconds()` 得 0，不是 -1），key 不存在才是空 Mono。

**④ 改配置必须 `clean`。** 删掉 `application.properties` 换成 `application.yml` 之后只跑
`package`，服务仍然起在 **8080**——`target/classes` 里残留的旧 `application.properties` 优先级高于 yml，
连里面写死的 `spring.redis.host=192.168.31.149` 都还生效。差点把数据写进别人的 Redis 实例。
`clean package` 打出来才只剩 `application.yml`。

**⑤ `keys()` 回来的是完整 key。** `/api/sessions` 一开始直接返回 `asura:session:u1`，
把内部 key 结构暴露给了调用方。要用 `keys.session("").length()` 剥前缀，并且这个"空前缀"
必须和真实 key 用同一个构造函数生成，否则长度算错一位就是每个 userId 少首字母。

**⑥ 登出只减分不删条目，会攒"僵尸成员"。** 最初登出只做 `ZINCRBY -1`，分数减到 0 的成员永远留在
ZSet 里，`ZCARD` 越滚越大，而排行榜又得靠 `score > 0` 把它们过滤掉——监控上"榜上有 100 人"、
接口只返回 3 个，排查时非常费劲。改成减到 0 就 `ZREM`，`stats.rankingSize` 与排行榜长度才一致。

**⑦ 配置项也是坑。** 原来写的是 Boot 3 之前的 `spring.redis.*`，Boot 4 已经改成 `spring.data.redis.*`；
旧配置不报错，只是悄悄不生效，然后连到 localhost:6379 上。

## 7. 测试

```bash
# 单元：不启 Spring，纯对象，63 条
mvn -B -pl asura-redis-reactive -am test

# 集成：起 redis:7-alpine 容器（基类在 asura-test 的 AbstractRedisIntegrationTest），11 条
mvn -B -pl asura-redis-reactive -am verify -Pintegration
```

**行覆盖 191/191 = 100%。** 单测全部是 mock 掉 `ReactiveRedisTemplate` 的纯对象测试，
Redis 命令一条不发；真链路（序列化、TTL、ZSet 计分）由 `SessionApiIT` 在容器上证。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `SessionServiceTest` | 13 | 纯单元 | `putAll → expire → zincr` 的订阅顺序、Hash 收拢成会话、查不到抛 404、登出减到 0 才摘成员、在线用户剥前缀并排序、stats 的 -1/-2 TTL 翻译 |
| `RankingServiceTest` | 5 | 纯单元 | 名次从 1 开始、分数 ≤ 0 过滤且不留空档、`top` 入参被 `ranking-size` 封顶、未上榜补 0 分 |
| `ProfileServiceTest` | 5 | 纯单元 | 命中缓存不回源、未命中才回源并按 TTL 写回、类型不符报 `ClassCastException`、evict 把删除计数翻成布尔 |
| `SessionControllerTest` | 7 | 纯单元 | 登录/查询/登出/在线列表/原始 Hash/统计的 DTO 映射，错误向上冒 |
| `RankingControllerTest` | 4 | 纯单元 | 榜单、单用户分数、资料、缓存失效的映射 |
| `ApiExceptionHandlerTest` | 2 | 纯单元 | 404 + `SESSION_NOT_FOUND`、400 + `INVALID_ARGUMENT` 的 `ProblemDetail` |
| `DtoMappingTest` | 5 | 纯单元 | 四个 `of` 的字段位置、`UserProfile` 的入参校验 |
| `RedisReactiveConfigTest` | 3 | 纯单元 | 四个序列化槽位齐全、key 明文可读 |
| `SessionPropertiesTest` | 6 | 纯单元 | 前缀去冒号、空白/负数 TTL/非正 size 拒绝 |
| `UserSessionTest` / `SessionKeysTest` / `LoginRequestTest` / `AsuraRedisReactiveApplicationTest` | 6+4+2+1 | 纯单元 | Hash 往返、key 拼接、请求体校验、启动类 |
| `SessionApiIT` | 11 | 集成 | 真 Redis 上的登录/查询/登出/榜单/资料缓存/TTL 与序列化 |

三个补测时的发现，都已改进主代码或断言方式：

1. **`top(0)` 会越过 `ranking-size` 上限**（已修）。原写法 `requested <= 0 ? 10 : Math.min(requested, size)`
   只对正数封顶，传 `top=0` 就直接按 10 条取。现在是 `Math.min(requested <= 0 ? 10 : requested, size)`。
2. **响应式里"创建 publisher" ≠ "发送命令"**。`logout` 里 `template.opsForZSet().incrementScore(...)`
   在组装期就求值，会话不存在时它只是没被订阅；所以 `verify(never())` 这类断言对响应式方法是错的，
   要断言真正有副作用的 `delete` 没被调用。
3. **`thenReturn(tuple(...))` 会抛 `UnfinishedStubbingException`**。`tuple(...)` 里自己带 `when(...)`，
   嵌套 stubbing 冲突；先把 tuple 建成局部变量再 `thenReturn`。

IT 侧值得复用的手法：

- **每个用例用带随机后缀的 userId**：容器是 JVM 级单例，多个用例共享同一个 Redis，
  用固定 id 会互相踩；随机后缀让用例之间天然隔离，也不必在每个用例前 `FLUSHDB`。
- **"写回缓存"用 Redis 里有没有 key 来断言**，而不是对比两次调用的耗时——耗时断言在本地环回上不稳定。
  `cachesProfileAfterFirstReadAndEvictsOnDemand` 直接 `template.hasKey(keys.profile(id))`，
  删掉缓存写入那行立刻红。
- **"僵尸成员已摘除"用 `ZSCORE` 断言为 null**，比断言"排行榜里看不到"强：后者在只做过滤、
  不删条目时也会通过。
- **`bodyValue(String)` 要显式带 `Content-Type`**，否则拿到的是 415 而不是期望的 400。

## 8. 上生产前要补的

- **`KEYS` 必须换成 `SCAN`**：现在 `/api/sessions` 和 `stats` 都用 `keys(pattern)`，Redis 单线程，
  key 一多就会阻塞所有请求。改成游标分批，并在接口上说明"结果可能不是快照"。
- **会话没有续期**：登录时设 30 分钟 TTL，之后不再刷新，用户操作到第 29 分钟被踢。真实系统要在每次读会话时
  `EXPIRE` 续期（注意别每次读都写，会造成大量无效写；可以用"剩余 TTL 小于一半时才续"）。
- **`stats` 的三个指标不是一致性快照**：`zip` 让三次查询并发，但它们不在一个事务里，
  结果可能来自不同时刻。要精确值得用 Lua 脚本或 `MULTI`。
- **没有连接池上限保护**：`lettuce.pool` 配了 8，但没配获取超时；Redis 抖动时会一直排队。
- **Cache-Aside 的失效是手动的**：写资料的接口现在不存在，真接上时必须"先写库再删缓存"，
  而且删缓存失败要重试（双删或订阅 binlog）。
- **没有 Redis 不可用时的降级**：现在 Redis 一挂，所有接口 500。会话/排行榜这类数据挂了确实没法服务，
  但资料缓存挂了应该能回源，值得加一层 `onErrorResume`。
