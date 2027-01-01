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
| 有界结果先收拢再写 | 服务层 `Flux`，出接口前 `collectList()` | `SessionController#online` |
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
java -jar asura-redis-reactive/target/asura-redis-reactive-1.6.11-SNAPSHOT.jar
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

# 在线用户（JSON 数组；元素是裸 userId，不带 key 前缀）
curl -s localhost:8131/api/sessions
# ["u1"]

# 排行榜（不传 top 取 10 条；top=0 / 负数回 400，不会静默按默认值）
curl -s "localhost:8131/api/ranking?top=5"
# [{"rank":1,"userId":"u1","score":1.0}]
curl -s "localhost:8131/api/ranking?top=0"
# {"detail":"top 必须是正整数，实际 0","status":400,"title":"请求参数不合法","code":"INVALID_ARGUMENT"}

# 单人分数
curl -s localhost:8131/api/ranking/u1

# 资料（首次回源并写回缓存，第二次直接命中）
curl -s localhost:8131/api/users/u1
# {"userId":"u1","username":"user-u1","email":"u1@asura.local","department":"平台组"}

# 主动失效
curl -s -X DELETE localhost:8131/api/users/u1/cache -w "%{http_code}\n"

# 统计（三个往返一次拿 + 一个进程计数）
curl -s localhost:8131/api/stats
# {"sessionCount":1,"rankingSize":1,"ttlSeconds":-1,"corruptSessionReads":0}

# 登出
curl -s -X DELETE localhost:8131/api/sessions/u1 -w "%{http_code}\n"   # 204
```

`ttlSeconds` 沿用 Redis 自己的语义：`-1` 永不过期，`-2` key 不存在。
`corruptSessionReads` 是本进程启动以来"会话 Hash 读不出来、按不存在处理"的次数（见第 6 节 ⑫）。

统计挂在 `/api/stats` 而不是 `/api/sessions/stats`：`userId` 是外部输入，集合路径下任何固定单词
（`stats`、`raw`、`export`…）都会和 `{userId}` 抢路由，Spring 一定优先常量段，于是"恰好叫这个名字"的用户
登录成功却永远读不出来。详见第 6 节 ⑪。

### 错误响应

所有错误（业务的和框架的）都是 `application/problem+json` 同一套信封：状态码在 `status`、
机器可读的错误码在 `code`、中文说明在 `detail`。**没有** `timestamp` / `path` / `error` 这套默认体。

| 场景 | 状态码 | `code` | `detail` |
| --- | --- | --- | --- |
| 会话不存在 / 已过期 | 404 | `SESSION_NOT_FOUND` | `会话不存在或已过期: u1` |
| 路径不存在 | 404 | `NOT_FOUND` | `资源不存在：/api/nope` |
| 方法不支持 | 405 | `METHOD_NOT_ALLOWED` | `请求方法不支持：PUT，该路径支持：DELETE, GET` |
| 内容类型不支持 | 415 | `UNSUPPORTED_MEDIA_TYPE` | `不支持的请求内容类型：text/plain，只接受：application/json, ...` |
| Accept 满足不了 | 406 | `NOT_ACCEPTABLE` | `无法按 Accept 指定的类型返回，该接口只产出：application/json, ...` |
| 参数类型错 | 400 | `INVALID_ARGUMENT` | `参数 top 的取值不合法：abc，需要 Integer`（附 `parameter`、`rejectedValue`） |
| 业务校验不过 | 400 | `INVALID_ARGUMENT` | `top 必须是正整数，实际 0` |
| 请求体读不出来 | 400 | `INVALID_BODY` | `请求体不合法：无法按 Content-Type 解析，请检查 JSON 结构与字段类型` |
| Redis 里的值读不出来（序列化失败） | 500 | `DATA_UNREADABLE` | 说明 + 原因，明确"需要人工确认后清理该 key" |
| Redis 里的 key 类型不对（`WRONGTYPE`） | 500 | `DATA_UNREADABLE` | 同一句说明 + Redis 原文，会话该是 Hash、榜单该是 ZSet，实际是别的类型 |
| 任何没被上面接住的异常 | 500 | `INTERNAL_ERROR` | 固定一句"服务内部错误，请稍后重试"，原始异常只进日志 |

这些框架 4xx 在本模块是 **WebFlux 那套异常**（`NoResourceFoundException`、`MethodNotAllowedException`、
`UnsupportedMediaTypeStatusException`、`NotAcceptableStatusException`、`ServerWebInputException`），
和 MVC 的同名状态不是同一批类，不能照搬 `ResponseEntityExceptionHandler` 的覆写写法。详见第 6 节 ⑮。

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
`zip` 之后总耗时等于最慢的那次。`/api/stats` 就靠它一次拿三个指标（外加一个进程计数）。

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

**⑥ 登出不能用"减 1 分"当离榜开关。** 最初登出做 `ZINCRBY -1`，分数减到 0 才 `ZREM`。
但分数是**累计登录次数**（`rankingOrdersByLoginCountDescending` 就是这个语义）：同一用户登录两次是 2 分，
登出一次变 1 分，永远减不到 0——人已经登出，却一直挂在活跃榜上，`stats.rankingSize` 也永远比在线人数大。
现在登出直接 `ZREM`：会话删了就该离榜，不需要拿分数当开关；`ZREM` 幂等，并发登出也不会把分数减成负数。
`top()` 里那个 `score > 0` 过滤保留，作为外部写入 0 分数据时的兜底。

**⑦ 配置项也是坑。** 原来写的是 Boot 3 之前的 `spring.redis.*`，Boot 4 已经改成 `spring.data.redis.*`；
旧配置不报错，只是悄悄不生效，然后连到 localhost:6379 上。

**⑧ `session-ttl` 只判正数挡不住亚毫秒。** `Duration.ofNanos(500_000)` 是正的，`isNegative()`/`isZero()`
都放行，但 `toMillis()` 截断成 **0**，落到 Redis 就是 `PEXPIRE key 0`——会话写完立刻被删，
`POST /api/sessions` 返回 201，紧接着 `GET` 就 404，日志里一条错误都没有。
校验改成 `toMillis() <= 0` 直接拒绝，错误信息里带上实际值。`asura-redis` 里的限流窗口、
幂等 TTL、缓存 TTL 是同一个坑，那边已于 `c7294607` 一并修掉。

**⑨ `cast(UserProfile.class)` 会把脏缓存变成永久 500。** 缓存 key 里如果是别的类型
（旧版本写进去的 `Map`、被别人复用的 key），`cast` 抛 `ClassCastException`；而这条脏数据不过期就
**每次请求都 500**，靠重启也治不好。改成 `ofType`：类型不匹配当作未命中，回源后覆盖掉它，能自愈。

**⑩ "先 `HLEN` 判存在、再 `DEL`"是两次往返，而且有竞态。** 两个并发登出都能看到 `size > 0`，
于是都往下走。现在只用一条 `DEL`：它的返回值就是"真正删掉了几个 key"，等于把"判存在 + 删"合成一个原子操作，
少一次 RTT。另外补了 `defaultIfEmpty(0L)`——命令万一没有返回值，按"不存在"报 404，
不能让登出静默返回 204 而会话还在。

**⑪ 集合路径下的固定单词会吃掉同名 `userId`。** `/api/sessions/{userId}` 和 `/api/sessions/stats` 同时存在时，
Spring 不是"先匹配变量段"，而是**常量段优先**——于是 `POST {"userId":"stats"}` 返回 201，紧接着
`GET /api/sessions/stats` 返回 200 但 body 是统计对象。两个请求都"成功"，用户永远读不到自己的会话。
这类冲突在单测里看不出来（单测直接调方法，不经过路由），只有起真端口、用一个叫 `stats` 的 userId `curl` 一遍才会暴露。
修法不是加正则约束变量段（`{userId:[^/]+}` 照样让常量段赢），而是**把统计挪出集合路径**：`/api/stats`。
`api` 前缀下的固定段只有 `sessions` / `stats` / `ranking` / `users`，不再和任何 `{userId}` 同级。

**⑫ 一条读不出来的 Hash 会让这个 userId 永久 500。** 会话是 Hash + JSON 序列化，值不是 JSON 时
（`redis-cli HSET` 手工写、其它语言写的、旧版本遗留）`entries()` 直接抛 `SerializationException`；
缺字段抛 `IllegalStateException`；字段是空串则在 record 构造器抛 `IllegalArgumentException`。
实测这三种分别落 **500（白板）/ 500（白板）/ 400「请求参数不合法」**——最后一个最离谱：
请求完全合法，坏的是库里的数据，却让调用方去改自己的参数；前两个则永远治不好，重启也没用。
现在统一按"会话不存在"返回 404（`SessionService.find` 里把三类错误 `onErrorResume` 成空序列），
调用方重新登录、用新 Hash 覆盖它即可。**但基础设施错误不能跟着一起吞**：只有这三类翻成 404，
连不上 Redis 仍然原样冒出去——否则一次 Redis 事故会伪装成"所有用户都没登录"，被重新登录的流量盖过去。
自愈是静默的，所以加了 `corruptSessionReads` 进 `/api/stats`，配合 warn 日志（带 key 与原始异常）。

**⑬ `Flux` 直出接口时，错误发生在 200 之后，状态码改不回来。** `/api/ranking` 原来是 `Flux`：
ZSet 里混进一个裸成员（`redis-cli ZADD asura:ranking 1 ghost`）时，前两个成员正常写出、
响应头和 200 已提交，第三个成员反序列化失败——客户端收到的是 **200 + 半截 JSON 数组**，
`curl` 里看到的末尾没有 `]`，而 HTTP 层完全正常响应。日志里那句
`ServerHttpResponse already committed (200 OK)` 就是现场。榜单被 `ranking-size` 限死、在线列表条数等于
`KEYS` 的扫描量，都没有"流式省内存"的好处，所以两个接口都改成 `collectList()` 再返回：
错误落在写出第一个字节之前，能变成 500 + `DATA_UNREADABLE`（反序列化失败专用 code）。

**⑭ `defaultValue = "0"` 会把"没传"和"传了 0"压成同一个值。** `?top=0` 曾经按默认值返回 10 条——
调用方要"一条都不要"，却拿到满满一页，且没有任何信号。改成 `Integer top`（`null` 才是没传）+
`limitOf()` 里显式拒绝 `<= 0`，返回 400 并把实际值写进消息。`asura-webflux` 的 `?max=0` 是同一个坑，
两个模块现在规则一致：**入参的"空"和"零"必须分开，别用默认值兜**。

**⑮ WebFlux 的框架 4xx 不是 MVC 那套异常，照搬 `ResponseEntityExceptionHandler` 会一条都接不到。**
本模块上一版的 advice 只处理自己抛的三种异常，剩下的框架错误全落到 Boot 默认体
`{timestamp,path,status,error}`：`error` 是英文 `Not Found` / `Method Not Allowed`，
和业务错误的 `problem+json` 完全是两种形状，前端得写两套解析。补的时候踩到的几点：

- 类名不一样：404 是 `org.springframework.web.reactive.resource.NoResourceFoundException`（只把路径
  塞进消息，没有 getter），405/415/406 是 `MethodNotAllowedException` /
  `UnsupportedMediaTypeStatusException` / `NotAcceptableStatusException`，都在 `org.springframework.web.server` 下。
  统一继承 `ResponseStatusException`，所以可以直接按具体类型分别接。
- **必须写 `@Order(HIGHEST_PRECEDENCE)`**：容器里还有 `WebFluxResponseStatusExceptionHandler`，不表态归属就不确定。
- `?top=abc` 这种参数类型错走的是 `ServerWebInputException`，detail 只有一句 `Failed to read HTTP message`；
  但**坏 JSON 也是这个异常**。用 `getMethodParameter()` 区分不了（`@RequestBody` 也是方法参数），
  真正的判据是原因链里有没有 `TypeMismatchException` / `NumberFormatException`：有才是"某个参数的值转不过去"，
  两者都没有才是请求体读不出来。搞错的话坏 JSON 会回"参数 request 的取值不合法：未知"，比默认体更误导。
- 参数名靠 `MethodParameter#getParameterName()`，它依赖编译时的 `-parameters`，拿不到就退到
  `MethodArgumentTypeMismatchException#getName()`，最后才写"未知参数"。

**⑯ `@ExceptionHandler` 漏一类异常，WebFlux 就自己回默认错误体，还带整条堆栈。**
`redis-cli SET asura:session:broken "x"` 再 `GET /api/sessions/broken`，Redis 回 `WRONGTYPE`，
`ApiExceptionHandler` 里只接了 `SerializationException`，没有 `RedisCommandExecutionException` 分支，
也没有 `Exception` 兜底——异常一路走到 `DefaultErrorWebExceptionHandler`，回的是
`{"timestamp","path","status":500,"error":"Internal Server Error","requestId","message":"WRONGTYPE …","trace":"io.lettuce.core.RedisCommandExecutionException: …整条堆栈…"}`。
这与本文开头的"没有 `timestamp`/`path`/`error` 这套默认体"直接相反，而且把 Redis 原文、包名、堆栈都给了调用方。
**判定标准：advice 里必须有 `Exception` 兜底；`server.error.include-message` / `include-stacktrace` 一律 `never`。**
兜底文案固定，异常对象只进日志——错误信息里出现 IP、密码、Redis 命令这类内容时，返回给调用方就是泄漏。

**⑰ `loginAt` 被写成字符串时，同一个 key 上两个接口给出互相矛盾的答案。**
`UserSession.fromHash` 里是 `((Number) loginAt).longValue()`。值不是 JSON 数字时（`redis-cli HSET … loginAt '"123"'`、
其它语言把毫秒戳当字符串写），反序列化本身是成功的，强转才抛 `ClassCastException`——
它不在 `SessionService` 的"数据读不出来"白名单（`SerializationException` / `IllegalStateException` /
`IllegalArgumentException`）里，于是：

```
GET /api/sessions/dirty1       → 500 {"code":"INTERNAL_ERROR","detail":"服务内部错误，请稍后重试"}
GET /api/sessions/dirty1/raw   → 200 {"username":"zhangsan","ip":"10.0.0.1","loginAt":"123"}
/api/stats 的 corruptSessionReads → 0
```

同一个 key，列表接口说"有这个人"，详情接口说"服务内部错误"，脏读计数一动不动——调用方只会重试，
运维在监控上也看不到任何异常。根因是同一份坏数据被分成"三种已知形态 + 一种漏网的"，
而 `find` 的 Javadoc 里其实已经写了"`loginAt` 被写成字符串"属于要翻 404 的那一类，代码却没覆盖。
现在在 `fromHash` 里显式判 `instanceof Number`，翻成 `IllegalStateException`，落到既有分支上：
404 `SESSION_NOT_FOUND` + `corruptSessionReads` +1，`/raw` 仍然是 200（数据还在，只是读不出来）。

**⑱ userId 不归一，同一个人能在榜单上占两个名次。**
`LoginRequest` 只判 `isBlank()`，`SessionKeys` 直接拼字符串，于是 `" u2 "` 与 `"u2"` 是两条完全独立的记录：

```
POST {"userId":" u2 ", …} → 201   key = asura:session: u2
POST {"userId":"u2",  …} → 201   key = asura:session:u2
GET  /api/sessions  → [" u2 ","a/b","dirty1","u2"]
GET  /api/ranking   → [{"rank":1,"userId":"u2"}, …, {"rank":3,"userId":" u2 "}]
```

分数语义是"累计登录次数"，`ZINCRBY` 按成员累加；成员名差一个空格，同一个人的两次登录就各得 1 分，
榜单看起来像两个人，`?top=N` 还会被这种重复项挤掉真实用户。日志和 `KEYS` 扫描结果里也是两种写法，
排查时先要花时间确认"是不是同一个人"。现在归一只做一次：`SessionKeys` 里 trim（key 的唯一构造点），
`SessionService.login/find/logout/rawHash` 与 `RankingService.of` 各归一一次（Hash、TTL、榜单成员、404 文案
用的是同一个字符串）。带空白读、带空白登出都能命中同一个会话，老数据的 `" u2 "` key 因为读时也 trim，
反而读不到了——这正是要的：带空白的 key 一个都不该有。


## 7. 测试

```bash
# 单元测试 113 条：不启 Spring，纯对象
mvn -B -pl asura-redis-reactive -am test

# 集成测试 28 条：起 redis:7-alpine 容器（基类在 asura-test 的 AbstractRedisIntegrationTest）
mvn -B -pl asura-redis-reactive -am verify -Pintegration
```

**行覆盖 331/331 = 100%，分支 142/142 = 100%，方法 96/96 = 100%。** 单测全部是 mock 掉 `ReactiveRedisTemplate` 的纯对象测试，
Redis 命令一条不发；真链路（序列化、TTL、ZSet 计分）由 `SessionApiIT` 在容器上证。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `SessionServiceTest` | 25 | 纯单元 | `putAll → expire → zincr` 的订阅顺序、Hash 收拢成会话、查不到抛 404、登出直接摘成员且不再减分、一条 `DEL` 判存在、`DEL` 空结果按不存在、在线用户剥前缀并排序、stats 的 -1/-2 TTL 翻译；**第三轮补**：三类"读不出来的数据"统一翻 404 并计数、基础设施错误照样冒出去、`rawHash` 对空/脏会话 404；**第五轮补**：`login`/`find` 对 userId 归一（Hash/TTL/榜单一处都不许带空白）、`loginAt` 是字符串时同样翻 404 并计数 |
| `RankingServiceTest` | 9 | 纯单元 | 名次从 1 开始、分数 ≤ 0 与 null 分过滤且不留空档、没传 top 时默认 10 且被 `ranking-size` 封顶、`top ≤ 0` 在发命令之前就报错、`of` 用 `ZREVRANK` 给真实名次、未上榜补 0 分与哨兵 rank 0；**第五轮补**：`of` 用归一后的成员名查，「 u1 」与「u1」是同一个人 |
| `ProfileServiceTest` | 6 | 纯单元 | 命中缓存不回源、未命中才回源并按 TTL 写回、脏类型当未命中回源并覆盖、evict 把删除计数翻成布尔；`loadSlowly` 的 `parkNanos` 用**先空跑热身、再连续回源 10 次、总耗时 ≥ 150ms** 钉住（单次 20ms 的断言在 2 核 runner 上会被冷加载开销盖住，删掉 `parkNanos` 照样绿；首轮也不能算进计时，它一个人就背着全部冷启动开销） |
| `SessionControllerTest` | 8 | 纯单元 | 登录/查询/登出/在线列表/原始 Hash/统计的 DTO 映射，错误向上冒；在线列表收拢成 List、中途出错在首字节前抛出 |
| `RankingControllerTest` | 6 | 纯单元 | 榜单（收拢成 List）、`top` 没传时把 `null` 透传、成员读不出来时错误先于第一个元素、单用户分数、资料、缓存失效 |
| `ApiExceptionHandlerTest` | 25 | 纯单元 | 404 + `SESSION_NOT_FOUND`、400 + `INVALID_ARGUMENT`、500 + `DATA_UNREADABLE` 的 `ProblemDetail`；**第四轮补**：404/405/415/406 五条框架错误各自的中文信封与 `code`、405 无支持列表、415 无内容类型、参数类型错（带/不带方法参数）、普通 `TypeMismatchException`、`NumberFormatException` 有/无消息、原因链自引用不死循环、路径摘取与参数名摘取的三种回退 |
| `DtoMappingTest` | 5 | 纯单元 | 四个 `of` 的字段位置、`UserProfile` 的入参校验 |
| `RedisReactiveConfigTest` | 3 | 纯单元 | 四个序列化槽位齐全、key 明文可读 |
| `SessionPropertiesTest` | 9 | 纯单元 | 前缀去冒号、空白/含空白字符前缀、null/负数/亚毫秒 TTL、非正 size 拒绝 |
| `UserSessionTest` / `SessionKeysTest` / `LoginRequestTest` / `AsuraRedisReactiveApplicationTest` | 8+5+3+1 | 纯单元 | Hash 往返、缺字段报错、key 拼接、请求体 null/空白校验、启动类 |
| `SessionApiIT` | 28 | 集成 | 真 Redis 上的登录/查询/登出/榜单/名次/资料缓存/TTL 与序列化，含"重复登录后登出仍在榜""脏缓存自愈"，以及第三轮新增的"userId 叫 stats 也能读""`/raw` 对空会话 404""裸 Hash→404 且计数""`top=0`→400""裸 ZSet 成员→5xx 而不是 200 半截数组"；**第四轮补**：未知路径/不支持的方法/不支持的内容类型/Accept 不满足/`top=abc`/坏 JSON 六条，每条都断言响应里没有 `timestamp`（即没落回默认错误体） |

几轮补测时的发现，都已改进主代码或断言方式：

1. **`top(0)` 会越过 `ranking-size` 上限**（已修）。原写法 `requested <= 0 ? 10 : Math.min(requested, size)`
   只对正数封顶，传 `top=0` 就直接按 10 条取。现在连"按 10 条兜底"这件事本身也取消了：
   `null` 才算没传，`<= 0` 直接 400（第 6 节 ⑭）。
2. **响应式里"创建 publisher" ≠ "发送命令"**。`logout` 里 `template.opsForZSet().incrementScore(...)`
   在组装期就求值，会话不存在时它只是没被订阅；所以 `verify(never())` 这类断言对响应式方法是错的，
   要断言真正有副作用的 `delete` 没被调用。
3. **`thenReturn(Flux.just(tuple(...)))` 会抛 `UnfinishedStubbingException`**。`tuple(...)` 里自己带
   `when(...)`，写在 `thenReturn(...)` 的参数里等于嵌套 stubbing；先把 tuple 建成局部变量再 `thenReturn`。
4. **`a == null || a.isBlank()` 的分支覆盖要测两遍**。只测 `null` 的话，短路之后第二个操作数从没执行过，
   分支覆盖永远停在 50%——`LoginRequest`、`UserSession`、`UserProfile` 三处都是这么补满的。

5. **Mockito 对包装类型的默认返回值不是 `null`，是 `0`/`false`/空集合。**
   `topSkipsTupleWithNullScore` 原来只 stub 了 `getValue()`，没 stub `getScore()`，
   而 `TypedTuple#getScore()` 返回 `Double`——mock 给的是 `0.0` 不是 `null`。
   所以那条用例实际测的是"0 分被过滤"（和下一条用例重复），`score == null` 那一支从头到尾没走到，
   分支覆盖卡在 139/140；本文上一版把它归因成"字节码里另一条边，正常请求碰不到"，是错的。
   现在显式 `when(noScore.getScore()).thenReturn(null)`，142/142 全绿。
   **判定标准：对 mock 的包装类型返回值，要断言"它到底是 null 还是 0"就不能靠默认值，必须显式 stub。**

IT 侧值得复用的手法：

- **每个用例用带随机后缀的 userId**：容器是 JVM 级单例，多个用例共享同一个 Redis，
  用固定 id 会互相踩；随机后缀让用例之间天然隔离，也不必在每个用例前 `FLUSHDB`。
- **"写回缓存"用 Redis 里有没有 key 来断言**，而不是对比两次调用的耗时——耗时断言在本地环回上不稳定。
  `cachesProfileAfterFirstReadAndEvictsOnDemand` 直接 `template.hasKey(keys.profile(id))`，
  删掉缓存写入那行立刻红。
- **"成员已离榜"用 `ZSCORE` 断言为 null**，比断言"排行榜里看不到"强：后者在只做过滤、
  不删条目时也会通过。`logoutAfterRepeatedLoginStillLeavesRanking` 先登录两次把分数做成 2，
  再登出，正是旧实现漏掉的那个场景。
- **脏缓存自愈也能在真链路上验**：直接用 `template.opsForValue().set(keys.profile(id), "旧格式的脏数据")`
  造一条类型不符的缓存，再打接口，断言 200 且缓存里已经变回 `UserProfile`。
- **`bodyValue(String)` 要显式带 `Content-Type`**，否则拿到的是 415 而不是期望的 400。
- **绕过序列化器造假数据要拿连接层，不能拿 template**：`template` 会替你序列化，
  写不出"别人写的脏值"。用 `connectionFactory.getReactiveConnection().hashCommands()
  .hSet(ByteBuffer…, ByteBuffer…, ByteBuffer…)` 直接写裸字节，才是 `redis-cli HSET` 的效果；
  ZSet 同理用 `zSetCommands().zAdd(...)`。这类用例必须 `finally` 里清掉成员——
  容器是 JVM 级单例，留着一条脏成员会让同类的其它用例跟着红。
- **接口从 `Flux` 改成 `Mono<List>` 后，客户端断言要跟着换**：`bodyToFlux(String.class)`
  会把整个 JSON 数组当成一个字符串元素，断言里就会出现 `["u-d8bb37b8"]` 这种套两层的结果；
  要 `bodyToMono(new ParameterizedTypeReference<List<String>>(){})`。

## 8. 上生产前要补的

- **`KEYS` 必须换成 `SCAN`**：现在 `/api/sessions` 和 `stats` 都用 `keys(pattern)`，Redis 单线程，
  key 一多就会阻塞所有请求。改成游标分批，并在接口上说明"结果可能不是快照"。
- **在线列表按 key 存在性判断，不看内容**：`/api/sessions` 只做 `KEYS` + 剥前缀，
  一条读不出来的 Hash 仍会出现在列表里，而点进去 `GET /api/sessions/{id}` 是 404。
  要一致就得逐条 `HGET` 校验，成本是 N 次往返；真做的话和 `SCAN` 一起改。
- **会话没有续期**：登录时设 30 分钟 TTL，之后不再刷新，用户操作到第 29 分钟被踢。真实系统要在每次读会话时
  `EXPIRE` 续期（注意别每次读都写，会造成大量无效写；可以用"剩余 TTL 小于一半时才续"）。
- **`stats` 的三个指标不是一致性快照**：`zip` 让三次查询并发，但它们不在一个事务里，
  结果可能来自不同时刻。要精确值得用 Lua 脚本或 `MULTI`。
- **没有连接池上限保护**：`lettuce.pool` 配了 8，但没配获取超时；Redis 抖动时会一直排队。
- **Cache-Aside 的失效是手动的**：写资料的接口现在不存在，真接上时必须"先写库再删缓存"，
  而且删缓存失败要重试（双删或订阅 binlog）。
- **没有 Redis 不可用时的降级**：现在 Redis 一挂，所有接口 500。会话/排行榜这类数据挂了确实没法服务，
  但资料缓存挂了应该能回源，值得加一层 `onErrorResume`。
