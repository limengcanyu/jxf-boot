# asura-caffeine

本地缓存的三层用法：按缓存空间独立配策略（`SimpleCacheManager`）、注解式（`@Cacheable`/`@CachePut`/`@CacheEvict`）、原生 API（`Cache#get(key, loader)` 单飞），外加一个能看命中率的监控端点。

## 1. 这个模块解决什么问题

Caffeine 本身只有"一个 Map + 淘汰策略"。真正容易写错的是它外面的三件事：

1. **所有缓存空间共用一套策略。** 直接 `new CaffeineCacheManager()` 就是这种效果，用户缓存和字典缓存被迫用同样的容量和过期时间。
2. **注解式缓存悄悄不生效。** 同类内部方法互调不过代理，`@Cacheable` 在自调用里等于一句注释。
3. **把 `null` 缓存起来。** 一次查不到就把空值钉在缓存里，等数据写进来了接口还返回 `null`，只能等过期。
4. **失败响应有两种形状。** 自己写的 handler 回 `{error, cache}`，框架默认的 400/404/405 回 `{timestamp, status, error, path}`，前端要写两套解析。

模块把这几件事都做成了可验证的形态：四个空间各自不同策略、注解只经代理调用、查不到直接抛 404（异常不产生缓存写入）、所有失败响应统一成 `{error, status, details?}`。

## 2. 运行

```bash
mvn -pl asura-caffeine -am -DskipTests=true clean package
java -jar asura-caffeine/target/asura-caffeine-1.6.11-SNAPSHOT.jar
```

端口 **8178**（原来是 8080，本机有个常驻 surefire 进程一直占着 8080，起不来）。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /api/users/{userId}` | 走 `@Cacheable(userCache)`，不存在返回 **404** |
| `POST /api/users` | 走 `@CachePut(userCache)`，不存在则新建；请求体走 Bean Validation，缺 `userId`、空白名字、非法年龄都返回 **400** |
| `DELETE /api/users/{userId}` | 走 `@CacheEvict(userCache)`，删库 + 清缓存 |
| `GET /api/goods/{goodsId}` | 走 `@Cacheable(goodsCache)`，不存在返回 **404** |
| `PUT /api/cache/users/{userId}` | 手动写缓存，204；请求体里的 `userId` 与路径不一致返回 **400** |
| `GET /api/cache/users/{userId}` | 手动读缓存，未命中 404（注意它与 `@Cacheable` 共用 `userCache`，查接口查过的 id 在这里会命中） |
| `DELETE /api/cache/users/{userId}` | 手动清单个 key，204 |
| `DELETE /api/cache/{cacheName}` | 清空整个空间；空间不存在返回 **404 + 结构化错误** |
| `GET /api/monitor/caches` | 四个空间的命中率、请求数、驱逐数、估算大小 |

```bash
# 第一次回源，第二次命中——监控里 requestCount 会变成 2，hitCount 变成 1
curl -s localhost:8178/api/users/1
curl -s localhost:8178/api/users/1
curl -s localhost:8178/api/monitor/caches
# {"userCache":{"hitRate":50.0,"requestCount":2,"hitCount":1,...},...}

# 查不到是 404，不是空 body + 200
curl -s -w " [%{http_code}]\n" localhost:8178/api/users/9999
#  [404]

# 缓存名写错也是 404，不是 500
curl -s -w " [%{http_code}]\n" -X DELETE localhost:8178/api/cache/noSuchCache
# {"error":"cache-not-configured","status":404,"details":"未配置的缓存空间：noSuchCache"} [404]

# 请求体缺 userId 是 400，不是 500（改前 @CachePut 的 SpEL 在这里 NPE）
curl -s -w " [%{http_code}]\n" -X POST localhost:8178/api/users \
  -H 'Content-Type: application/json' -d '{"userName":"没有ID"}'
# {"error":"invalid-argument","status":400,"details":"userId: userId 不能为空"} [400]
```

### 错误响应分档

| 场景 | 状态码 | `error` |
| --- | --- | --- |
| 字段校验失败（`@Valid`） | 400 | `invalid-argument`（`details` 逐字段列出原因） |
| 业务入参不一致（路径 `userId` ≠ 请求体 `userId`） | 400 | `invalid-argument` |
| 请求体不是合法 JSON / 字段类型不符 | 400 | `malformed-json` |
| 路径变量类型错（`/api/users/abc`） | 400 | `invalid-argument` |
| 用户 / 商品 / 缓存条目不存在 | 404 | `user-not-found` / `goods-not-found` / `cache-entry-not-found` |
| 缓存空间没配置 | 404 | `cache-not-configured` |
| 路径不存在 | 404 | `not-found` |
| 方法不支持 | 405 | `method-not-allowed` |
| Content-Type 不支持（`text/plain` 打 JSON 接口） | 415 | `unsupported-media-type` |
| Accept 里没有 JSON（`application/xml`） | 406 | `not-acceptable` |
| 其它任何异常 | 500 | `internal-error`（只回通用文案） |

## 4. 类与约定

```
org.asura.caffeine
├── config/CaffeineCacheProperties        caffeine.cache.configs.<name> 绑定，时间用 Duration
├── config/CaffeineCacheConfig            逐个构建 CaffeineCache，四个必需空间缺失即启动失败
├── controller/BizDataController          注解式缓存 + 手动缓存两组接口
├── controller/CacheMonitorController     命中率等指标
├── dto/UserDTO, GoodsDTO                 请求体兼缓存 value，校验约束直接写在 UserDTO 上
├── dto/ApiErrorResponse                  统一错误体 {error, status, details?}
├── exception/CacheNotConfiguredException 缓存名不存在（404）
├── exception/ResourceNotFoundException   用户/商品/缓存条目不存在（404）
├── exception/GlobalExceptionHandler      统一出口，十条 @ExceptionHandler
├── repository/UserRepository             模拟库，loadCount 用于验证"没打到库"
├── repository/GoodsRepository            同上，让商品缓存也有回源可观测
├── service/BizDataService(+Impl)         @Cacheable/@CachePut/@CacheEvict + 手动 cache 操作
└── service/UserCacheService              原生 Caffeine，演示单飞
```

约定：

- **四个空间名是常量**（`CaffeineCacheConfig.USER` 等），注解里不写字面量。改了 yaml 没改常量，启动就会报缺哪个。
- **"查不到"用异常表达，不用 `null`**。service 直接抛 `ResourceNotFoundException`，只有一条出口；返回 `null` 要求每个调用方都记得判空，漏一处就是空 body + 200。异常也不会产生 `@Cacheable` 的缓存写入，所以"空值不缓存"变成结构性的，而不是靠一句 `unless`。
- **配置类不进组件扫描**：`CaffeineCacheProperties` 不标 `@Component`，由 `CaffeineCacheConfig` 上的 `@EnableConfigurationProperties` 显式引入。用 `@Component` 时"它是不是 bean"藏在包扫描路径里，换启动类就悄悄失效。
- **错误出口只有一个**：`GlobalExceptionHandler` 带 `@Order(HIGHEST_PRECEDENCE)`，所有失败响应都是 `{error, status, details?}`。兜底虽然接 `Exception`，但只回 `系统内部错误`，状态码仍是 500——不把内部细节透给调用方，也不假装成功。

## 5. 关键实现说明

**每个空间单独建 `CaffeineCache`。** `CaffeineCacheManager` 默认给所有空间套同一策略。这里遍历配置逐个 `Caffeine.newBuilder()`，交给 `SimpleCacheManager`——它不做任何策略推断，你给什么就是什么。

**启动时就校验四个必需空间。** 漏配一个的话，运行期第一次走到 `@Cacheable` 才抛 `NoSuchCacheException`，报错位置离原因很远。现在启动直接说"缺 dictCache"。

**查不到就抛，异常不进缓存。** 仓储层查不到返回 `null`，service 立刻转成 `ResourceNotFoundException`。`@Cacheable` 只在方法正常返回时写缓存，抛异常不写——所以既不会把空值钉在缓存里，也不会出现"数据后来写进去了接口还返回空"。

**`CacheStats.hitRate()` 在零请求时返回 1.0。** 这不是"没有数据"，是"100% 命中"。监控直接乘 100 会显示完美的命中率，而实际一次请求都没有。`CacheMonitorController` 在 `requestCount == 0` 时显式返回 0。

**`cache.get(key, loader)` 自带单飞。** 并发未命中同一 key 时只有一个线程回源，其余等结果。不要在外面写 `if (get==null) { load(); put(); }`——那就是缓存击穿。

**`@Cacheable` 默认不单飞，必须显式 `sync = true`。** 这一条和上一条是同一个 key、同一份数据，但两条路径默认行为相反：
`sync = false`（默认）时 20 个线程同时打一个冷 key，**20 个线程各回源一次**（实测 `loadCount = 20`）；
加 `sync = true` 之后同一 key 只有一个线程进方法，其余等它的结果（`loadCount = 1`，真机 `/api/monitor/caches`
的 `missCount` 也是 1）。两个查询方法都带了 `sync = true`，否则"演示单飞"和"实际业务"就是各说各话。
注意 `sync = true` 不能与 `unless` 同时使用——这也正好和本模块"查不到就抛异常"的选择相容。

**错误响应自己定格式，不看 `Accept`。** `body()` 里统一设 `contentType(application/json)`。
不设的话 Spring 写 body 前还要按调用方的 `Accept` 协商一次：客户端写 `Accept: application/xml` 时，
连"用户不存在"这种 404 的 body 都写不出去，Spring 记一条 `Failure in @ExceptionHandler`
然后把响应转成 `sendError(500)`。实测改前 `curl -H 'Accept: application/xml' /api/users/999`
拿到的是 **500 + `Content-Length: 0`** —— 一次客户端写错 Accept 的请求，表现成服务端崩了。

**406 单独接，并且返回字节数组。** 协商已经失败，处理器再返回 `ResponseEntity<ApiErrorResponse>`
仍然会被协商一次，结果一样是 500。所以 406 那条把 body 预渲染成 `byte[]` + 显式 `Content-Type`：
响应头里已有具体媒体类型时 Spring 直接用它选转换器，不再协商。

**移除监听不打 value。** 只记 key 和 `RemovalCause`，级别 DEBUG。过期高峰时 INFO 打印整个对象会把日志打爆。

## 6. 配置项

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | 8178 | |
| `caffeine.cache.configs.<name>.maximum-size` | 10000 | 容量上限 |
| `caffeine.cache.configs.<name>.expire-after-write` | 无 | 写后过期，`1m` / `30s` |
| `caffeine.cache.configs.<name>.expire-after-access` | 无 | 访问后过期，`60m` / `24h` |
| `caffeine.cache.configs.<name>.record-stats` | true | 关掉后监控里该空间的统计全是 0 |

当前四个空间：`userCache`（写后 1 分钟）、`goodsCache`（访问后 1 小时）、`orderCache`（写后 2 分钟）、`dictCache`（访问后 24 小时）。`orderCache` / `dictCache` 只演示"策略可以完全不同"，没有对应业务代码。

`refreshAfterWrite` 在 Spring 的 `CaffeineCache` 上不可用（需要 `LoadingCache`），配了也不生效，这里没有暴露这个开关。

## 7. 测试

```bash
# 单元 50 条，秒级
mvn -B -pl asura-caffeine -am test

# 集成 13 条：6 条注解式缓存（必须走真代理）+ 7 条 HTTP 错误形状（必须真起端口）
mvn -B -pl asura-caffeine verify -Pintegration
```

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `CaffeineCacheConfigTest` | 5 | 按配置建缓存、零配置启动失败、缺必需空间点名报错、`recordStats` 开关真的生效、`expireAfterWrite`/`expireAfterAccess`/`maximumSize` 真的落到 Caffeine 的 policy 上（两个 `if` 写反会被抓） |
| `UserRepositoryTest` | 3 | 未知 id 返回 `null` 而不是造人、`save`/`delete` 往返、回源计数与归零 |
| `GoodsRepositoryTest` | 2 | 两个内置商品、未知 id 返回 `null`、回源计数与归零 |
| `UserCacheServiceTest` | 6 | 二次命中、并发单飞（8 线程只回源 1 次）、驱逐后重载、`put` 直写不回源、`clear` 全清、回源被中断仍返回数据且归还中断标记 |
| `CacheMonitorControllerTest` | 4 | 零请求 hitRate 是 0 不是 100、一问一中是 50%、四个空间都在、非 `CaffeineCache` 实现被跳过 |
| `BizDataControllerTest` | 13 | 200/404 两种查询、手动缓存往返、清空已知/未知空间、`@CachePut` 建新用户、`DELETE` 返回 204 并清缓存条目；缺 `userId` 是 400 不是 500、空白名/越界年龄/非法手机号被拒且不写缓存、路径与请求体 `userId` 不一致是 400、坏 JSON 与路径变量类型错是 400、未知路径 404 与方法不支持 405 的形状 |
| `GlobalExceptionHandlerTest` | 14 | 字段错误拼成 `字段: 原因`、只有全局错误时的兜底文案、类型不匹配带参数名、缺查询参数、未知路径不拼出双斜杠、405 与 415 都不被 ServletException 父子关系抬成 500、兜底 500 只回通用文案且**真的写日志**、406 带 JSON body、所有错误响应都带 `Content-Type` |
| `HttpErrorShapeIT` | 7 | 真起端口验 404/405/415/400/406 的状态码与 `{error,status,details}` 形状——框架异常有没有被自己的兜底吞成 500，只有这条路测得出；其中两条专测 `Accept: application/xml` 下 404 与 406 都不能退化成 500 |
| `CacheAnnotationIT` | 6 | `@Cacheable` 二次不打库、`@CachePut` 覆盖、`@CacheEvict` 后重载并抛 404、**查不到时不写缓存**、商品走独立空间、**20 线程并发未命中只回源一次**（去掉 `sync = true` 这条立刻变 20） |

`CacheAnnotationIT` 每条用例前都清缓存 + 归零计数 + 恢复被删的用户。共享同一个 Spring 上下文时，缓存和计数都是全局状态，不重置的话断言成立与否取决于执行顺序。

行覆盖 212/212 = 100%，分支 40/40，方法 76/76（本轮改动后重新跑过，仍是满覆盖）。补测时踩到的两个点：`CacheMonitorController` 的 `instanceof CaffeineCache` 假分支构造不出来，因为 `CaffeineCacheConfig` 只会产出 `CaffeineCache`——只能手工塞一个 `ConcurrentMapCache` 进 `SimpleCacheManager` 才走得到；回源被中断的用例不能"睡一会儿再 interrupt"（时机不可控），改成在子线程里先 `Thread.currentThread().interrupt()` 再调 `get`，`Thread.sleep` 一进就抛，`catch` 稳定命中。

## 8. 踩过的坑

**监控显示 100% 命中率，其实一次请求都没有。** `CacheStats.hitRate()` 在 `requestCount == 0` 时返回 `1.0`。刚启动的缓存看起来"完美"，比不显示更危险。判空后显式返回 0。

**注解缓存默认是击穿的：20 并发 = 20 次回源。** `@Cacheable(sync = false)` 是默认值，同一 key 的并发未命中
不会合并，每个线程各进一次方法。这个模块另一半（`UserCacheService`）用原生 `cache.get(key, loader)` 演示了单飞，
文档也写着"不要自己写 get-then-load"，但真正对外提供接口的注解路径却是击穿的——两处写着同一件事、行为相反。
判断依据不能只看文档，要压并发看回源次数：`sync = true` 前后是 20 与 1。

**`computeIfAbsent` 让 404 永远走不到。** 原仓储 `findById` 用 `computeIfAbsent` 给任何 id 都造一个用户，于是"查不到"这个分支不存在，`unless = "#result == null"` 也从没生效过。改成 `store.get()` 返回 `null` 之后，404 和"不缓存空值"才同时成为可测的行为。

**注解不生效的三种原因，按出现频率排：** 同类自调用（不过代理）、`value` 写错缓存名（`NoSuchCacheException`）、`CacheManager` 被别的自动配置顶掉。第一种最隐蔽——代码看起来完全正确。

**`@CachePut` 不是"更新缓存里已有的值"。** 它无条件执行方法体，再把返回值写进缓存。所以 `updateUser` 内部还是得真的写库，否则缓存和库会分叉。

**`@CachePut(key = "#user.userId")` 在 `userId` 为 null 时是 500。** SpEL 求值直接 NPE，穿透到全局兜底就是"服务端崩了"，而真正的原因是调用方少传了一个字段。入口加 `@Valid` + `@NotNull` 之后，它变成一条能说清原因的 400。

**手动写缓存的 key 与 value 里带的 id 必须一致。** 改前 `PUT /api/cache/users/1` 带 `{"userId":999}` 会安静地写进 `key=1, value.userId=999`，之后所有读 1 的调用都拿到别人的数据，而且从缓存里看不出是谁写错了。现在不一致直接 400。

**`@Valid` 才让约束注解生效。** 只给 DTO 标 `@NotBlank`/`@Min` 而控制器漏写 `@Valid`，是"看着有校验、实际不校验"的典型：空白名字、`age=-5` 照样 200 并写进缓存。

**`spring-boot-starter-cache` 只是抽象层。** 没有 `caffeine` 依赖时，Boot 会自动退化到 `ConcurrentMapCacheManager`，缓存"能用"，但容量、过期、统计全都不生效——很容易误判成"配了没用"。

**删资源文件后要 `clean`。** `target/classes` 里残留的旧 `application.yml` 会继续被加载，端口看起来"改了没生效"。

**`Caffeine.stats()` 在没开 `recordStats` 时不会抛异常。** 它返回一份全零的统计，`policy().isRecordingStats()` 才是判断依据。所以"忘了开统计"的表现是监控里全是 0，而不是报错——别把它当成"缓存没工作"。

**`NoResourceFoundException` 的构造器参数顺序是 `(HttpMethod, message, resourcePath)`**，第三个才是路径，且 `getResourcePath()` 返回值不带前导斜杠。按 `(method, path, message)` 传，单测会"绿"但其实什么都没断言到。

**`Accept` 不兼容时，404 会变成 500 + 0 字节。** 错误处理器返回 `ResponseEntity<ApiErrorResponse>` 而不设 `Content-Type`，
Spring 写 body 前还要协商一次；客户端写 `Accept: application/xml` 时协商必然失败，Spring 记
`Failure in @ExceptionHandler` 后放弃写 body，把响应转成 `sendError(500)`。服务端日志里是一条 500，
客户端拿到零字节——两边的线索都不是"Accept 头写错了"。修法：错误响应统一带 `contentType(application/json)`。
