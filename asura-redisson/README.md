# asura-redisson

Redisson 的生产级用法：分布式锁（模板 + 注解 + 看门狗续期）、令牌桶限流、带 TTL 的分布式 Map、
分布式任务执行器、远程服务。重点不是"API 怎么调"，而是**哪些写法在线上会出事**。

## 1. 目录结构

```
org.asura.redisson
├── config
│   ├── RedissonConfig          # JsonJacksonCodec、线程数（连接参数走 spring.data.redis.*）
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
│   └── HelloServiceImpl
├── demo/DemoOrderService       # @DistributedLock 示例
└── web/RedissonDemoController
```

## 2. 启动

```bash
docker run -d --name asura-redisson-redis -p 6379:6379 redis:7-alpine
mvn -pl asura-redisson -am spring-boot:run
```

端口 8092（`asura-redis` 用 8091，避免同时启动冲突）。Redis 地址用 `REDIS_HOST` / `REDIS_PORT` 覆盖。

## 3. 接口

| 场景 | 命令 | 观察点 |
| :--- | :--- | :--- |
| 注解锁 | 并发 `curl -X POST localhost:8092/redisson/lock/orders/O-1/pay` | 同一订单串行；不同订单号可并行 |
| 抢占式锁 | `curl -X POST "localhost:8092/redisson/lock/try?name=job-1&waitMillis=0"` | 拿不到返回 409，不阻塞 |
| 分布式 Map | `curl -X POST "localhost:8092/redisson/cache/demo/k1?value=v1&ttlSeconds=30"` | 返回 `ttlMillis`；GET 带命中与剩余 TTL |
| 令牌桶 | `curl "localhost:8092/redisson/rate-limit?name=api&permits=3&windowSeconds=10"` | 超过配额返回 429 |
| 分布式任务 | `curl -X POST "localhost:8092/redisson/tasks/sum?from=1&to=100"` | 返回 taskId 与结果 5050 |
| 远程服务 | `curl "localhost:8092/redisson/remote/hello?name=asura"` | 通过 Redis 调用到注册的实例 |

## 4. 关键设计说明

**锁必须 try/finally + 判断持有者**。`unlock()` 前要 `isHeldByCurrentThread()`：如果业务超时导致锁已过期，
不判断就会把**别人刚拿到的锁**删掉，这是分布式锁最典型的生产事故。`DistributedLockService` 已经封好。

**leaseTime 传 -1 用看门狗**。写死 10s 租期，业务跑 15s 时锁在第 10 秒就没了，等于没锁；
传 -1 由 Redisson 每 10s 自动续期，实例宕机后停止续期、锁自然过期。适合"耗时不可控"的业务。

**注解锁的 key 必须带业务维度**。`@DistributedLock(key = "'demo:pay:' + #orderId")`，
如果写成固定字符串，全站请求会被串成一条线。切面只对**外部调用**生效，同类内部 `this.method()` 不走代理。

**`-parameters` 是 SpEL 的前提**。父 POM 已给 `maven-compiler-plugin` 打开 `<parameters>true</parameters>`，
否则 `#orderId` 解析不到，运行时直接抛 `SpelEvaluationException`。

**worker 线程池必须可关闭**。`Executors.newFixedThreadPool` 默认非守护线程，测试/JVM 退出会卡住；
`TaskWorkerRegistrar` 用守护线程 + `@PreDestroy deregisterWorkers()`，否则 Redis 里会残留已死实例的 worker 记录。

**编解码器换成 JSON**。Redisson 默认 Kryo，写进 Redis 是二进制，线上排障只能靠猜；
`JsonJacksonCodec` 可读、可用 `redis-cli` 核对。代价是任务/缓存对象需要无参构造 + setter（或用 record + `@JsonCreator`）。

**远程服务不是 RPC 替代品**。它没有超时重试、没有负载均衡策略，消息在 Redis 里排队，Redis 挂了全断。
只适合少量内部方法调用，对外接口仍应用 HTTP/gRPC。

## 5. 测试

```bash
mvn -pl asura-redisson -am test                  # 单元：DistributedLockAspectTest（Mockito，不连 Redis）
mvn -pl asura-redisson -am verify -Pintegration  # 集成：Testcontainers 起 redis:7-alpine
```

集成测试覆盖：并发互斥（最大并发数=1）、等待超时失败、可重入、异常释放、缓存 TTL 与独立过期、
令牌桶配额、任务序列化执行。容器基类见 `asura-test`。

## 6. 上生产前请自查

- 集群部署时 Redisson 的 `RLock` 基于 Redis 主从，**主从切换瞬间可能丢锁**；强一致场景需 RedLock 或改用数据库/etcd 方案。
- 锁的粒度要小：不要 `lock("order")`，要 `lock("order:" + id)`。
- 锁内不要做远程调用、不要等用户输入、不要 sleep 长于租期。
- `RRateLimiter` 的 `trySetRate` 只在未初始化时生效，改配额需要 `setRate` 或先 `delete`。
- 每个 Redisson key 都带业务前缀，多应用共用 Redis 时才不会打架。
- 监控 `redisson_*` 指标（连接数、命令延迟），连接池打满通常表现为业务线程阻塞而非报错。