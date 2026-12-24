# asura-redisson

Redisson 的生产级用法：分布式锁（模板 + 注解 + 看门狗续期）、令牌桶限流、带 TTL 的分布式 Map、
分布式任务执行器、远程服务。重点不是"API 怎么调"，而是**哪些写法在线上会出事**。

## 1. 目录结构

```
org.asura.redisson
├── config
│   ├── RedissonConfig          # JsonJackson3Codec、线程数（连接参数走 spring.data.redis.*）
│   └── AsuraLockProperties     # 锁的默认 waitTime / leaseTime / key 前缀
├── lock
│   ├── DistributedLockService  # tryLock / execute（推荐入口）
│   ├── DistributedLock         # 注解：key 用 SpEL，进入加锁、退出释放
│   ├── DistributedLockAspect
│   └── LockAcquisitionException
├── cache/RedissonCacheService  # RMapCache，单 key 独立 TTL
├── rate/RedissonRateLimiterService  # RRateLimiter 令牌桶
├── executor
│   ├── TaskWorkerRegistrar     # 注册 worker（守护线程池 + 关闭时注销）
│   ├── DistributedTaskService  # 提交任务并带超时等待
│   └── SumTask                 # 可序列化任务
├── remote
│   ├── RemoteServiceRegistrar  # 把 HelloService 注册成远程服务
│   └── HelloServiceImpl        # 接口与 DTO 来自 asura-redisson-interface
├── demo/DemoOrderService       # @DistributedLock 示例
└── web/RedissonDemoController
```

## 2. 启动

```bash
docker run -d --name asura-redisson-redis -p 6379:6379 redis:7-alpine
mvn -pl asura-redisson -am spring-boot:run
```

端口 **8093**（原 8092 与 `asura-custom-starter-test` 撞了，已改；`asura-redis` 用 8091）。
Redis 地址用 `REDIS_HOST` / `REDIS_PORT` 覆盖，默认 `127.0.0.1:6379`。

## 3. 接口

| 场景 | 命令 | 观察点 |
| :--- | :--- | :--- |
| 注解锁 | 并发 `curl -X POST localhost:8093/redisson/lock/orders/O-1/pay` | 同一订单串行；不同订单号可并行 |
| 抢占式锁 | `curl -X POST "localhost:8093/redisson/lock/try?name=job-1&waitMillis=0"` | 拿不到返回 409，不阻塞 |
| 分布式 Map | `curl -X POST "localhost:8093/redisson/cache/demo/k1?value=v1&ttlSeconds=30"` | 返回 `ttlMillis`；GET 带命中与剩余 TTL |
| 令牌桶 | `curl "localhost:8093/redisson/rate-limit?name=api&permits=3&windowSeconds=10"` | 超过配额返回 429 |
| 分布式任务 | `curl -X POST "localhost:8093/redisson/tasks/sum?from=1&to=100"` | 返回 taskId 与结果 5050 |
| 远程服务 | `curl "localhost:8093/redisson/remote/hello?name=asura&repeat=2"` | 通过 Redis 调用到注册的实例，返回文本/实例 id/服务端时刻；`name` 超 64 字符或含控制字符、`repeat` 越界都是 400 |
| 远程探测 | `curl "localhost:8093/redisson/remote/ping"` | 服务端时刻与往返耗时；`clockSkewMillis` 是两端时钟偏差的粗估 |

## 4. 关键设计说明

**参数校验要发生在拿远程代理之前。** `remoteHello()` 原来写成
`return remoteService().hello(new HelloRequest(name, repeat))`——Java 从左到右求值，先执行的是
`remoteService()`，参数非法时也已经碰过一次 `RedissonClient`。改成先 `new HelloRequest(...)`
再取代理：校验失败直接由类上的 `@ExceptionHandler(IllegalArgumentException.class)` 变成 400，
一次远程链路的准备工作都不做。这个顺序问题是在补"超长 name → 400"的测试时才暴露的
（不打桩 `redissonClient` 就 NPE）。

**锁必须 try/finally + 判断持有者**。`unlock()` 前要 `isHeldByCurrentThread()`：如果业务超时导致锁已过期，
不判断就会把**别人刚拿到的锁**删掉，这是分布式锁最典型的生产事故。`DistributedLockService` 已经封好。

**leaseTime 传 -1 用看门狗**。写死 10s 租期，业务跑 15s 时锁在第 10 秒就没了，等于没锁；
传 -1 由 Redisson 每 10s 自动续期，实例宕机后停止续期、锁自然过期。适合"耗时不可控"的业务。

**注解锁的 key 必须带业务维度**。`@DistributedLock(key = "'demo:pay:' + #orderId")`，
如果写成固定字符串，全站请求会被串成一条线。切面只对**外部调用**生效，同类内部 `this.method()` 不走代理。

**`@DistributedLock` 只能标在方法上**。注解原来把 `@Target` 写成 `{METHOD, TYPE}`，但切面的切点是
`@annotation(...)`——只匹配方法级。标在类上既不报错、也不加锁，压测时才发现"锁根本没生效"。
现在 `@Target` 收窄成 `METHOD`，标错位置直接编译失败；要有测试盯着（`DistributedLockContractTest`），
否则下次有人"顺手"加回 `TYPE` 又会回到静默失效。

**`-parameters` 是 SpEL 的前提**。父 POM 已给 `maven-compiler-plugin` 打开 `<parameters>true</parameters>`，
否则 `#orderId` 解析不到，运行时直接抛 `SpelEvaluationException`。

**worker 线程池必须可关闭**。`Executors.newFixedThreadPool` 默认非守护线程，测试/JVM 退出会卡住；
`TaskWorkerRegistrar` 用守护线程 + `@PreDestroy deregisterWorkers()`，否则 Redis 里会残留已死实例的 worker 记录。

**编解码器换成 JSON，用 Jackson 3 的 `JsonJackson3Codec`，且不要传自己的 ObjectMapper**。Redisson 默认 Kryo，
写进 Redis 是二进制，线上排障只能靠猜；JSON 可读、可用 `redis-cli` 核对。

迁移时踩到一个坑：`JsonJackson3Codec(ObjectMapper)` 这个构造器**只是把 mapper 存下来**，不启用 Redisson 需要的
default typing。远程服务把参数序列化进 `Object[]`，没有类型信息，服务端读出来是一堆 `LinkedHashMap`，
方法一调用就炸——`RemoteServiceIT` 四条全红，服务端日志只有一句 `Can't process the remote service request`，
客户端则统一表现为 ACK 超时。正确用法是无参构造 `new JsonJackson3Codec()`：它自己 build 的 mapper 带了
default typing 和 `UuidMixin`/`ThrowableMixIn`。

`Instant` 的格式不用再管：Jackson 3 把 `java.time` 内建进 databind，默认就写 ISO-8601 字符串
（`WRITE_DATES_AS_TIMESTAMPS` 默认关），也不再需要 Jackson 2 时代的 `JavaTimeModule`。
这条是远程服务踩出来的历史教训，见下一段。

**远程服务的失败模式是"超时"，不是"报错"**。DTO 里有一个 `Instant` 字段没被 codec 支持，服务端抛了
`InvalidDefinitionException`，但异常没有回到调用方——客户端等 30 秒拿到 `RemoteServiceTimeoutException`，
之后连 `ping()` 都报 `No ACK response after 1000ms`。一次序列化失败把整条通道打成不可用，
日志里只有"超时"两个字。所以远程服务的契约必须有集成测试兜住（`RemoteServiceIT`），不能只写单元测试。

**远程服务下线必须反注册**。`RemoteServiceRegistrar` 加了 `@PreDestroy deregister(HelloService.class)`：
少了这一步，滚动发布后 Redis 里还留着已关闭实例的服务记录，调用方继续往里投请求，
表现是"偶发超时"而两边日志都干净。和 `TaskWorkerRegistrar` 的 `deregisterWorkers()` 是同一个道理，
差别只在 `RRemoteService` 要按接口类型反注册。Redis 已经不可用时只记日志，别让关闭流程抛异常。

**契约放在 `asura-redisson-interface` 模块**。接口和 DTO 单独一个模块，调用方只依赖它，
不用把服务端实现、Web 层、数据库驱动一起拉进来。设计约束和踩坑记录都在那个模块的 README 里。

**`entries()` / `keys()` 是全量读，别放进请求路径**。`RMapCache` 底层是 hash，这两个方法走 `HGETALL` / `HKEYS`，
一次把整个 cache 搬回客户端；Redis 单线程，大 cache 上等于把整个实例卡住。方法名很容易让人当成"遍历一下"，
所以在 javadoc 和这里都标了：只在运维排查、小数据量下用，要遍历就 `keys()` 定位后逐个 `get()`。

**远程服务不是 RPC 替代品**。它没有服务发现、没有负载均衡策略、不保证"恰好执行一次"（调用方超时会重发），
消息在 Redis 里排队，Redis 挂了全断。只适合少量内部方法调用，对外接口仍应用 HTTP/gRPC。

## 5. 测试

```bash
# 单元（Mockito / 反射，不连 Redis）
mvn -pl asura-redisson -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o

# 集成：Testcontainers 起 redis:7-alpine
mvn -pl asura-redisson -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

行覆盖 **259/259 = 100%**，分支 82/82，方法 83/83。

集成测试覆盖：并发互斥（最大并发数=1）、等待超时失败、可重入、异常释放、缓存 TTL 与独立过期、
令牌桶配额、任务序列化执行、远程服务 DTO 字段往返与并发调用。容器基类见 `asura-test`，
跑完记得清容器（只清 `label=org.testcontainers=true`）。

当前规模：89 条单元 + 15 条集成：

| 单元测试类 | 条数 | 测什么 |
| --- | --- | --- |
| `DistributedLockAspectTest` | 6 | SpEL 拼 key、拿不到锁直接失败、方法抛异常也解锁、key 空/`null` 退化成 `类名#方法名`、解析出空白 key 立刻拒绝 |
| `DistributedLockServiceTest` | — | 默认参数、超时/中断、只释放自己持有的锁、可重入计数 |
| `RedissonConfigTest` | 3 | 定制器换 `JsonJackson3Codec` 并把线程数放到 `max(4, 核数*2)`；codec 编码 `Instant` 与契约 DTO 时时间都是 ISO 字符串 |
| `HelloServiceImplTest` / `RemoteServiceRegistrarTest` | 3 + 3 | 服务端实现按 repeat 拼文本、带回实例标识与 `Instant`；注册时按接口类型登记、下线时按接口类型反注册、Redis 不可用也不抛 |
| `TaskWorkerRegistrarTest` | 7 | 注册传 workerCount、注销先于关池、Redis 不可用时只记日志、worker 线程是守护线程且带序号、worker 数 < 1 构造期拒绝 |
| `DistributedTaskServiceTest` | 9 | 成功/超时/中断三种结局、远端异常透出 message、无 message 兜底成异常类名、timeout 为 null/0/负数在提交前拒绝 |
| `AsuraLockPropertiesTest` | 6 | 默认值、负租期归一成 -1ms、正租期按秒换算、`wait-time` 为 null/负数拒绝、`key-prefix` 为空拒绝 |
| `DistributedLockContractTest` | 1 | `@DistributedLock` 的 `@Target` 只含 `METHOD`（类级注解不会生效） |
| `LockAcquisitionExceptionTest` | 2 | 消息里带锁名与等待毫秒数、`null` 等待时间记 `-1ms`（不 NPE） |
| 其余 | — | 缓存 TTL 校验、令牌桶参数校验、`SumTask`、controller 契约 |

`RedissonConfigTest` 是这次补的重点：它不走我们自己的 ObjectMapper，而是直接用 `JsonJackson3Codec` 的
**编解码器**——线上跑的就是 codec 内部那个带 default typing 的 mapper，拿另一个 mapper 测等于没测。
Jackson 2 时代这里验的是"装了 `JavaTimeModule` 才能往返"，现在验的是"不装模块也是 ISO 字符串"，
因为 Jackson 3 已经把 `java.time` 收进了 databind。

## 6. 上生产前请自查

- 集群部署时 Redisson 的 `RLock` 基于 Redis 主从，**主从切换瞬间可能丢锁**；强一致场景需 RedLock 或改用数据库/etcd 方案。
- 锁的粒度要小：不要 `lock("order")`，要 `lock("order:" + id)`。
- 锁内不要做远程调用、不要等用户输入、不要 sleep 长于租期。
- `RRateLimiter` 的 `trySetRate` 只在未初始化时生效，改配额需要 `setRate` 或先 `delete`。
- 每个 Redisson key 都带业务前缀，多应用共用 Redis 时才不会打架。
- 监控 `redisson_*` 指标（连接数、命令延迟），连接池打满通常表现为业务线程阻塞而非报错。