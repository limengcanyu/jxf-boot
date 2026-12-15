# asura-caffeine

本地缓存的三层用法：按缓存空间独立配策略（`SimpleCacheManager`）、注解式（`@Cacheable`/`@CachePut`/`@CacheEvict`）、原生 API（`Cache#get(key, loader)` 单飞），外加一个能看命中率的监控端点。

## 1. 这个模块解决什么问题

Caffeine 本身只有"一个 Map + 淘汰策略"。真正容易写错的是它外面的三件事：

1. **所有缓存空间共用一套策略。** 直接 `new CaffeineCacheManager()` 就是这种效果，用户缓存和字典缓存被迫用同样的容量和过期时间。
2. **注解式缓存悄悄不生效。** 同类内部方法互调不过代理，`@Cacheable` 在自调用里等于一句注释。
3. **把 `null` 缓存起来。** 一次查不到就把空值钉在缓存里，等数据写进来了接口还返回 `null`，只能等过期。

模块把这三件事都做成了可验证的形态：四个空间各自不同策略、注解只经代理调用、所有查询用 `unless = "#result == null"` 挡空值。

## 2. 运行

```bash
mvn -pl asura-caffeine -am -DskipTests=true clean package
java -jar asura-caffeine/target/asura-caffeine-1.3.0-SNAPSHOT.jar
```

端口 **8178**（原来是 8080，本机有个常驻 surefire 进程一直占着 8080，起不来）。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /api/users/{userId}` | 走 `@Cacheable(userCache)`，不存在返回 **404** |
| `POST /api/users` | 走 `@CachePut(userCache)`，不存在则新建 |
| `DELETE /api/users/{userId}` | 走 `@CacheEvict(userCache)`，删库 + 清缓存 |
| `GET /api/goods/{goodsId}` | 走 `@Cacheable(goodsCache)`，不存在返回 **404** |
| `PUT /api/cache/users/{userId}` | 手动写缓存，204 |
| `GET /api/cache/users/{userId}` | 手动读缓存，未命中 404 |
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
# {"error":"cache-not-configured","cache":"noSuchCache"} [404]
```

## 4. 类与约定

```
org.asura.caffeine
├── config/CaffeineCacheProperties        caffeine.cache.configs.<name> 绑定，时间用 Duration
├── config/CaffeineCacheConfig            逐个构建 CaffeineCache，四个必需空间缺失即启动失败
├── controller/BizDataController          注解式缓存 + 手动缓存两组接口
├── controller/CacheMonitorController     命中率等指标
├── dto/UserDTO, GoodsDTO, CacheErrorResponse
├── exception/CacheNotConfiguredException 缓存名不存在
├── exception/GlobalExceptionHandler      只把这一个异常转成 404
├── repository/UserRepository             模拟库，loadCount 用于验证"没打到库"
├── repository/GoodsRepository            同上，让商品缓存也有回源可观测
├── service/BizDataService(+Impl)         @Cacheable/@CachePut/@CacheEvict + 手动 cache 操作
└── service/UserCacheService              原生 Caffeine，演示单飞
```

约定：

- **四个空间名是常量**（`CaffeineCacheConfig.USER` 等），注解里不写字面量。改了 yaml 没改常量，启动就会报缺哪个。
- **查询方法用 `null` 表示"查不到"**，controller 负责转 404。不用 `Optional` 是因为 `@Cacheable` 缓存 `Optional.empty()` 和缓存 `null` 是两种不同语义，容易混。
- **配置类不进组件扫描**：`CaffeineCacheProperties` 不标 `@Component`，由 `CaffeineCacheConfig` 上的 `@EnableConfigurationProperties` 显式引入。用 `@Component` 时"它是不是 bean"藏在包扫描路径里，换启动类就悄悄失效。
- **`exception/` 只处理一类异常**，不拦 `Exception`。演示模块里 500 应该继续是 500。

## 5. 关键实现说明

**每个空间单独建 `CaffeineCache`。** `CaffeineCacheManager` 默认给所有空间套同一策略。这里遍历配置逐个 `Caffeine.newBuilder()`，交给 `SimpleCacheManager`——它不做任何策略推断，你给什么就是什么。

**启动时就校验四个必需空间。** 漏配一个的话，运行期第一次走到 `@Cacheable` 才抛 `NoSuchCacheException`，报错位置离原因很远。现在启动直接说"缺 dictCache"。

**`null` 不缓存。** 仓储层查不到返回 `null`，`@Cacheable(unless = "#result == null")` 挡住它。否则一次查不到会把 key 缓存成空，数据后来写进去了接口还是 `null`。

**`CacheStats.hitRate()` 在零请求时返回 1.0。** 这不是"没有数据"，是"100% 命中"。监控直接乘 100 会显示完美的命中率，而实际一次请求都没有。`CacheMonitorController` 在 `requestCount == 0` 时显式返回 0。

**`cache.get(key, loader)` 自带单飞。** 并发未命中同一 key 时只有一个线程回源，其余等结果。不要在外面写 `if (get==null) { load(); put(); }`——那就是缓存击穿。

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
# 单元 30 条，秒级
mvn -B -pl asura-caffeine -am test

# 集成 5 条（注解式缓存必须走真代理）
mvn -B -pl asura-caffeine verify -Pintegration
```

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `CaffeineCacheConfigTest` | 4 | 按配置建缓存、零配置启动失败、缺必需空间点名报错、`recordStats` 开关真的生效 |
| `UserRepositoryTest` | 3 | 未知 id 返回 `null` 而不是造人、`save`/`delete` 往返、回源计数与归零 |
| `GoodsRepositoryTest` | 2 | 两个内置商品、未知 id 返回 `null`、回源计数与归零 |
| `UserCacheServiceTest` | 6 | 二次命中、并发单飞（8 线程只回源 1 次）、驱逐后重载、`put` 直写不回源、`clear` 全清、回源被中断仍返回数据且归还中断标记 |
| `CacheMonitorControllerTest` | 4 | 零请求 hitRate 是 0 不是 100、一问一中是 50%、四个空间都在、非 `CaffeineCache` 实现被跳过 |
| `BizDataControllerTest` | 8 | 200/404 两种查询、手动缓存往返、清空已知/未知空间、`@CachePut` 建新用户、`DELETE` 返回 204 并清缓存条目 |
| `CacheAnnotationIT` | 5 | `@Cacheable` 二次不打库、`@CachePut` 覆盖、`@CacheEvict` 重载、**空值不缓存**、商品走独立空间 |

`CacheAnnotationIT` 每条用例前都清缓存 + 归零计数 + 恢复被删的用户。共享同一个 Spring 上下文时，缓存和计数都是全局状态，不重置的话断言成立与否取决于执行顺序。

行覆盖 158/158 = 100%，分支 28/28。补测时踩到的两个点：`CacheMonitorController` 的 `instanceof CaffeineCache` 假分支构造不出来，因为 `CaffeineCacheConfig` 只会产出 `CaffeineCache`——只能手工塞一个 `ConcurrentMapCache` 进 `SimpleCacheManager` 才走得到；回源被中断的用例不能"睡一会儿再 interrupt"（时机不可控），改成在子线程里先 `Thread.currentThread().interrupt()` 再调 `get`，`Thread.sleep` 一进就抛，`catch` 稳定命中。

## 8. 踩过的坑

**监控显示 100% 命中率，其实一次请求都没有。** `CacheStats.hitRate()` 在 `requestCount == 0` 时返回 `1.0`。刚启动的缓存看起来"完美"，比不显示更危险。判空后显式返回 0。

**`computeIfAbsent` 让 404 永远走不到。** 原仓储 `findById` 用 `computeIfAbsent` 给任何 id 都造一个用户，于是"查不到"这个分支不存在，`unless = "#result == null"` 也从没生效过。改成 `store.get()` 返回 `null` 之后，404 和"不缓存空值"才同时成为可测的行为。

**注解不生效的三种原因，按出现频率排：** 同类自调用（不过代理）、`value` 写错缓存名（`NoSuchCacheException`）、`CacheManager` 被别的自动配置顶掉。第一种最隐蔽——代码看起来完全正确。

**`@CachePut` 不是"更新缓存里已有的值"。** 它无条件执行方法体，再把返回值写进缓存。所以 `updateUser` 内部还是得真的写库，否则缓存和库会分叉。

**`spring-boot-starter-cache` 只是抽象层。** 没有 `caffeine` 依赖时，Boot 会自动退化到 `ConcurrentMapCacheManager`，缓存"能用"，但容量、过期、统计全都不生效——很容易误判成"配了没用"。

**删资源文件后要 `clean`。** `target/classes` 里残留的旧 `application.yml` 会继续被加载，端口看起来"改了没生效"。