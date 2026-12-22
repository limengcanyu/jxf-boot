# asura-redis-jedis

把 Spring Data Redis 的底层驱动从 Lettuce 换成 Jedis 的示例：计数、限流、对象缓存。

## 1. 这个模块解决什么问题

- 换驱动要改什么——答案是**只改 pom**，业务代码一行不动，因为 `RedisTemplate` 面向的是 `RedisConnectionFactory` 抽象；
- 计数器为什么必须用 Lua 而不是 `INCR` + `EXPIRE` 两条命令；
- `RedisTemplate` 与 `StringRedisTemplate` 的序列化差异会怎么咬人；
- 反序列化的类型白名单怎么开才不算给自己挖坑。

## 2. 运行前提

```bash
docker run -d --name asura-redis -p 16379:6379 redis:7-alpine
```

然后：

```bash
mvn -pl asura-redis-jedis -am clean package -DskipTests=true
REDIS_HOST=127.0.0.1 REDIS_PORT=16379 \
java -jar asura-redis-jedis/target/asura-redis-jedis-1.6.0-SNAPSHOT.jar
```

端口 8133。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/redis/counter/{name}?ttlSeconds=60` | 自增并返回当前值、剩余 TTL |
| `POST` | `/redis/counter/{name}/reset` | 清掉计数器 |
| `GET` | `/redis/limit/{name}?limit=3` | 固定窗口限流，放行 200，超出 429 |
| `POST` | `/redis/cache/{key}` | 写缓存，body `{"value":"...","ttlSeconds":120}` |
| `GET` | `/redis/cache/{key}` | 读缓存，未命中 404 |
| `DELETE` | `/redis/cache/{key}` | 删缓存 |

## 4. 类与 key 的约定

| 类 | 职责 |
| --- | --- |
| `config/RedisConfig` | `RedisTemplate` 的序列化四件套与类型白名单 |
| `service/CounterService` | 原子自增、固定窗口限流，两段 Lua 脚本 |
| `service/CacheService` | 对象缓存，读写删 |
| `controller/RedisController` | 六个接口 |

| key 前缀 | 用途 |
| --- | --- |
| `asura:counter:{name}` | 计数器 |
| `asura:counter:limit:{name}` | 限流窗口 |
| `asura:cache:{key}` | 对象缓存 |

前缀互不包含，按 `asura:counter:*` 清理不会误伤缓存。

## 5. 关键实现说明

**换驱动只需要排除 Lettuce。** `spring-boot-starter-data-redis` 默认带 `lettuce-core`，
把它排除、引入 `jedis` 之后，Boot 的 Redis 自动配置会改成 `JedisConnectionFactory`。
业务代码完全不需要知道这件事——这也是为什么 `RedisTemplate` 要注入 `RedisConnectionFactory` 而不是具体实现。

**`INCR` 后面跟 `EXPIRE` 会漏窗口。** 两条命令之间如果连接断了，key 会永久留着、没有过期时间，
计数器的窗口再也复位不了，等于把用户永久锁死。改成一段 Lua 在 Redis 里原子执行，没有这个缝隙：

```lua
local current = redis.call('INCR', KEYS[1])
if current == 1 then
    redis.call('EXPIRE', KEYS[1], ARGV[1])
end
return current
```

**`EXPIRE` 只在第一次自增时设。** 每次自增都重设 TTL，计数器就永远不会过期，窗口滑动成"从最后一次访问算起"，
和"固定窗口"的语义不符。测试里专门断言了第二次自增不能重置 TTL。

**序列化四件套缺一个就会在运行期炸。** 只设 `key` 和 `value`、不设 `hashKey` / `hashValue`，
一旦用到 Hash 就报 `Cannot serialize value of type ... without a serializer`。
编译期完全看不出来，只有真发一次 HSET 才暴露。

**类型白名单不是可选项。** `GenericJacksonJsonRedisSerializer` 要把对象还原成原类型，
就得在 JSON 里写 `@class`，而默认类型（`enableUnsafeDefaultTyping`）等于给反序列化开了个可以构造任意类的入口——
Redis 里只要能写数据，就能触发 `new` 链。这里用 `BasicPolymorphicTypeValidator` 限定到
`org.asura.redis.jedis`、`java.util`、`java.lang` 三个前缀。

**`redis-om-spring` 已经删掉了。** 原模块靠它做 RediSearch 的文档仓库，但 2.0.10 是最后一版：
它的 `RedisModulesClient` 在 Sentinel 分支里直接 `new redis.clients.jedis.JedisSentineled`，
而该类在 jedis 8.0 已被删除（7.4.1 还在）。两条路都走不通：

| jedis 版本 | 结果 |
| --- | --- |
| 8.0.2（Boot 4.2 默认） | `NoClassDefFoundError: redis/clients/jedis/JedisSentineled` |
| 7.4.1（有该类） | `NoSuchMethodError: DefaultJedisClientConfig$Builder.autoNegotiateProtocol(boolean)` —— Spring Data Redis 4.2 要的是 jedis 8 的 API |

上游没有更新的版本（Maven Central 上 2.0.10 就是 latest）。而 `om` 包里的 `@RestController`、
`@Configuration`、`@EnableRedisDocumentRepositories` 原本也全被注释掉了，那些类从来没生效过，
所以整体删除，模块回到"换驱动"这一个主题。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8133` | |
| `spring.data.redis.host` | `${REDIS_HOST:localhost}` | 原配置写死 `192.168.242.129` |
| `spring.data.redis.port` | `${REDIS_PORT:6379}` | 原配置 `6381` |
| `spring.data.redis.jedis.pool.*` | `max-active=8` 等 | 换驱动后池参数仍在这个前缀下 |

## 7. 测试

```bash
mvn -B -pl asura-redis-jedis -am test                  # 47 条纯单元，行覆盖 100%
mvn -B -pl asura-redis-jedis -am verify -Pintegration  # 16 条集成（RedisDemoIT 9 + HttpErrorShapeIT 7）
```

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `CounterKeyTest` | 4 | 纯单元 | key 前缀、计数器与限流 key 不冲突、缓存前缀独立、两个前缀互不包含 |
| `CounterServiceTest` | 9 | 纯单元 | KEYS/ARGV 顺序与单位、脚本返回类型是 `Long`、null 返回值兜底（自增→0、限流→拒绝）、TTL 的 -1/-2 归零 |
| `CacheServiceTest` | 5 | 纯单元 | key 自动带前缀、`set` 带 TTL、命中/未命中、`delete` 返回 false/null 都当 false |
| `RedisControllerTest` | 11 | 纯单元（standalone MockMvc） | 各接口状态码与字段名、限流 429 不退化成 200、缓存未命中 404、缺 `ttlSeconds` 返回 400 |
| `ApiExceptionHandlerTest` | 13 | 纯单元 | 浮点值点名到字段（含两段引用链取最后一段、无引用链、null message 三种）、非法参数、类型不匹配、缺参、404/405/415、兜底 500 |
| `RedisConfigTest` | 4 | 纯单元 | key/hashKey 用字符串、value/hashValue/default 三处都是 JSON、写进 Redis 是带 `@class` 的 JSON 且能读回原类型 |
| `HttpErrorShapeIT` | 7 | 集成（真端口 + 真 Redis） | `ttlSeconds:1.9` 回 400 且点名 `ttlSeconds`、body 不含 `trace` 与 `tools.jackson`、`0` 与 `-5` 都是 400 且不把 Redis 的 `invalid expire time` 漏出去、`?limit=abc` 400、未知路径 404 中文、PUT 405、`text/plain` 415、合法请求仍 200 |
| `RedisDemoIT` | 9 | 集成 | 自增从 1 开始、TTL 只在首次设置、限流前 3 放行第 4 拒、key 带前缀、reset 后重来、对象缓存类型不丢、缓存 TTL、删除后读不到、两个模板序列化差异 |

集成测试继承 `asura-test` 的 `AbstractRedisIntegrationTest`（`redis:7-alpine`，JVM 级单例，
Docker 不可用时跳过）。

## 8. 踩过的坑

- **`StringRedisTemplate` 和 `RedisTemplate` 不能混着读写同一个 key。** 前者写裸字符串，
  后者写 JSON：用 `RedisTemplate` 写 `"v"` 存进去的是带引号的 `"v"`，用 `StringRedisTemplate` 读会看到引号；
  反过来用 `StringRedisTemplate` 写，`RedisTemplate` 读会直接抛
  `Unrecognized token 'raw': was expecting (JSON String, ...)`。
- **`GenericJacksonJsonRedisSerializer` 没有无参构造器**，必须传 `tools.jackson.databind.ObjectMapper`
  或用 `create(builder -> ...)`；沿用旧的 `new GenericJackson2JsonRedisSerializer()` 写法编译不过。
- **Bean 名冲突会让自定义 `RedisTemplate` 悄悄失效。** Boot 的 `RedisAutoConfiguration`
  也提供名为 `redisTemplate` 的 bean，但它标了 `@ConditionalOnMissingBean`，所以自定义的优先。
  如果把自定义 bean 换个名字，容器里就会出现两个 `RedisTemplate<String, Object>`，注入点按类型匹配会报歧义。
- **没有 `@ExceptionHandler` 的模块，堆栈是直接回给调用方的。** 4.6.134 之前这里一条错误出口都没有：
  `{"ttlSeconds":1.9}` 落到 Boot 默认错误页 `{timestamp,status,error,trace,path}`，`trace` 里整条
  Java 栈（包名、类名、框架版本）全泄；本机 devtools 还会把 `server.error.include-stacktrace` 默认成
  `always`，线上靠 profile 兜不住。现在统一走 `ApiExceptionHandler`（ProblemDetail），并在 `application.yml`
  显式写 `include-stacktrace: never`。
- **`ttlSeconds: -5` 会一路打到 Redis 才报 500。** `ERR invalid expire time in 'set' command` 是下游的错，
  变成 500 就是"服务坏了"，实际是调用方给了非法值。控制器入口先挡 `<= 0`，回 400 并点名。
- **`ttlSeconds: 0` 不报错，是"永久缓存"。** Spring Data Redis 把 0 当作不设过期，
  接口返回 200、日志无痕，症状是内存慢慢涨。同一个 `<= 0` 判断顺带把它挡了。
- **`keys()` 在生产环境是 `O(N)` 阻塞命令。** 测试里用它清场没问题，业务代码里用 `SCAN`。
- **`getExpire` 对不存在的 key 返回负数**（-2），这里统一折成 `Duration.ZERO`，
  否则接口会把 `-2` 当成"还剩 -2 秒"返回给前端。