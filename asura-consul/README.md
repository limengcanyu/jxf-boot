# asura-consul

Spring Cloud Consul 的两件事：配置中心（KV 读配置 + 热更新）与服务注册发现。

## 1. 这个模块解决什么问题

用 Consul 做配置中心，最容易踩的不是代码，是**配置的连接地址写错了地方**：

```yaml
spring:
  config:
    import: "consul:localhost:8500"   # 地址写在这里
  cloud:
    consul:
      host: localhost
      port: 8500                      # 再写一遍，而且这一份不生效
```

`consul:` 后面带了 `host:port`，`ConsulConfigDataLocationResolver` 就以它为准，`spring.cloud.consul.host/port` 对**配置读取**和**健康检查**全部失效。表现是：改 `spring.cloud.consul.port` 没反应，请求还是打原来的地址，而且不报配置错误——只报一个莫名奇妙的 `config data resource ... cannot be found`。

本模块原来就是这么写的，实测确认了这一点。正确写法是 import 只写 `consul:`，地址全部交给 `spring.cloud.consul.*`：

```yaml
spring:
  config:
    import: "consul:"
  cloud:
    consul:
      host: ${CONSUL_HOST:localhost}
      port: ${CONSUL_PORT:8500}
```

## 2. 运行前提

需要一个 Consul：

```bash
docker run -d --name asura-consul -p 8500:8500 hashicorp/consul:1.20
```

写入配置（KV 路径 = `prefixes[0]` / `default-context` / `data-key`，即 `config/asura-consul/data`）：

```bash
curl -X PUT -d 'app:
  name: from-consul
  env: prod' http://localhost:8500/v1/kv/config/asura-consul/data
```

然后：

```bash
mvn -pl asura-consul -am clean package -DskipTests=true
java -jar asura-consul/target/asura-consul-1.6.10-SNAPSHOT.jar
```

端口 8153。Consul 不在默认地址时用环境变量：`CONSUL_HOST=10.0.0.5 CONSUL_PORT=8501 java -jar ...`。

**没有 Consul 时应用起不来**——这是刻意的。原来的 `optional:consul:...` 会让应用静默降级成"全是默认值"，看起来一切正常，实际什么配置都没读到。

实测（`--spring.cloud.consul.port=1` 指向一个死端口）：进程在装配阶段就退出，报

```
Config data resource '[ConsulConfigDataResource@... context = 'config/asura-consul,default/', ...,
  failFast = true, ...]' via location 'consul:' does not exist
Check that the value 'consul:' at ... application.yml is correct, or prefix it with 'optional:'
```

Spring Cloud Consul 5.1 里 `spring.cloud.consul.config.fail-fast` 默认就是 `true`，**别去把它改成 false**：
那等于把 `optional:` 的静默降级又请回来。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/config` | 返回 `{"appName":"...","env":"..."}`，值来自 Consul |
| `GET` | `/actuator/health` | 聚合健康，给人看 |
| `GET` | `/actuator/health/readiness` | Consul service check 打的就是这个（见 §5） |

```bash
curl http://localhost:8153/config
# {"appName":"from-consul","env":"prod"}
```

验证热更新（不用重启）：

```bash
curl -X PUT -d 'app:
  name: hot-reloaded
  env: staging' http://localhost:8500/v1/kv/config/asura-consul/data
sleep 3 && curl http://localhost:8153/config
# {"appName":"hot-reloaded","env":"staging"}
```

启第二个实例，看服务发现：

```bash
java -jar asura-consul/target/asura-consul-1.6.10-SNAPSHOT.jar --server.port=8154
curl -s http://localhost:8500/v1/catalog/service/asura-consul | grep -E 'ServiceName|ServicePort'
# 两个实例，端口 8153 / 8154
```

## 4. 类与约定

| 类 | 职责 |
| --- | --- |
| `AsuraConsulApplication` | 启动类 |
| `controller/ConfigController` | 读 `app.name` / `app.env`，返回 JSON |

约定：

- **import 里只写 `consul:`**，地址一律走 `spring.cloud.consul.host/port`；
- **不写 `optional:`**，连不上就让它启动失败，不要静默降级；
- `instance-id` 用 `${spring.application.name}-${random.uuid}`，硬编码 id 多实例会互相覆盖；
- `service-name` 统一（本模块是 `asura-consul`），多实例靠 `instance-id` 区分——这样 catalog 里才是"一个服务两个实例"，服务发现才有意义；
- `@RefreshScope` 不能打在 record 上（CGLIB 代理不了 final 类），要热更新的 Bean 用普通类 + `@Value`。

## 5. 关键实现说明

**`@RefreshScope` 是热更新的开关。** Consul 的 KV watch（`watch.delay: 1000`）检测到变化后触发刷新，`@RefreshScope` 的 Bean 会被销毁重建，下次调用重新解析 `@Value`。没有这个注解，注入值在启动时就固定了，改 KV 只能重启。

**默认值写成"未配置"而不是 `dev`。** `@Value("${app.env:dev}")` 在没读到 Consul 时会返回 `dev`，看起来像正常配置；写成"未配置"一眼就能看出是没读到。

**健康检查打 readiness 分组，不能打 `/actuator/health`。** 默认的 `health-check-path` 是 `/actuator/health`，而这个端点的聚合结果里包含 Consul 自己的健康指标——Consul 正好拿它判断本实例活没活，于是成了自我引用回路：Consul 一抖动（GC、leader 选举、网络抖动），所有实例的聚合状态同时 DOWN，Consul 把它们一次性标 critical，服务发现列表被清空，客户端全部打不通。这不是理论风险，是这套组合最常见的线上事故。

改成 `health-check-path: /actuator/health/readiness` 后就断了这个回路：readiness 分组只反映"进程准备好接流量"，不看 Consul。代价是要打开探针分组 `management.endpoint.health.probes.enabled: true`——不打开这个路径是 404，注册上去的检查永远失败，实例永远 critical，比原配置更糟（静默下线）。

**`health-check-critical-timeout: 1m` 用来清死实例。** `instance-id` 带 `${random.uuid}`，每次重启都是新 id；进程被 `kill -9`、机器断电时没人调注销接口，旧条目就一直留在 catalog 里，客户端按 passing 过滤还是能选到它，请求直接打空。设了 critical 超时后，Consul 会把连续 critical 超过 1 分钟的实例自己摘掉。

**多实例不需要两个 profile 文件。** 原来 `application-instance1.yml` / `instance2.yml` 跟主配置重复了 90%，只有 `server.port` 和 `instance-id` 不同。现在 `instance-id` 带 `${random.uuid}`，端口用命令行参数覆盖即可，两个文件删掉。

**groupId 统一。** 原来是 `org.asura.consul`，全仓唯一的例外，改为继承父 POM 的 `io.github.jiangxingfeng`。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8153` | HTTP 端口 |
| `CONSUL_HOST` / `spring.cloud.consul.host` | `localhost` | Consul 地址 |
| `CONSUL_PORT` / `spring.cloud.consul.port` | `8500` | Consul HTTP 端口 |
| `spring.cloud.consul.config.prefixes` | `config` | KV 根路径 |
| `spring.cloud.consul.config.default-context` | `asura-consul` | KV 二级路径（= 应用名） |
| `spring.cloud.consul.config.data-key` | `data` | KV 里的 key 名 |
| `spring.cloud.consul.config.watch.delay` | `1000` | 轮询间隔（毫秒） |
| `spring.cloud.consul.discovery.health-check-path` | `/actuator/health/readiness` | service check 目标，**不要**用聚合的 `/actuator/health` |
| `spring.cloud.consul.discovery.health-check-interval` | `10s` | 检查间隔 |
| `spring.cloud.consul.discovery.health-check-critical-timeout` | `1m` | 持续 critical 多久后自动注销死实例 |
| `management.endpoint.health.probes.enabled` | `true` | 打开 liveness/readiness 分组，上面第一条依赖它 |

## 7. 测试

```bash
mvn -pl asura-consul -am test                      # 12 条单元
mvn -pl asura-consul -am verify -Pintegration      # + 6 条集成
```

行覆盖 **6/6 = 100%**（本模块没有分支代码）。

单元（不起 Spring 上下文——`spring.config.import: consul:` 在环境准备阶段就要连 Consul，没容器直接启动失败）：

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `ConfigControllerTest` | 4 | 读到值时原样返回；没注值时为 null（兜底是 `@Value` 默认值的事，不在 controller 里）；`ConfigView` 只有 `appName`/`env` 两个组件；类上有 `@RefreshScope` |
| `AsuraConsulApplicationTest` | 8 | `@SpringBootApplication` 与 `main` 委托；`spring.config.import` 必须是 `consul:` 且不含地址；KV 路径由 `prefixes` + `default-context` + `data-key` 拼成 `config/asura-consul/data`；`instance-id` 带 `${random.uuid}`；暴露 `refresh` 端点；检查路径是 `/actuator/health/readiness` 且探针分组已打开；`health-check-critical-timeout` 为 `1m`、间隔 `10s` |

配置类测试全部读 `application.yml` 原文（SnakeYAML）再断言，不启容器：这几条配置改错了
**不会报错，只会静默失效**——`spring.config.import: consul:localhost:8500` 之后
`spring.cloud.consul.host/port` 全线不生效，`instance-id` 去掉随机后缀则多实例互相覆盖，
到线上才发现。真实交互仍由下面的 IT 兜。

集成（Testcontainers 起 `hashicorp/consul:1.20`，本地不用装 Consul）：

| 用例 | 断言 |
| --- | --- |
| `configComesFromConsul` | `/config` 返回的是 KV 里的 `from-consul`/`prod`，不是默认值 |
| `serviceIsRegistered` | Consul catalog 里有 `asura-consul`，`ServicePort` 等于当前实例端口，**`ServiceAddress` 是 Consul 能回连的地址** |
| `healthIsUp` | `/actuator/health` 是 `UP` |
| `instanceIsPassingTheHealthCheck` | `/v1/health/service/asura-consul?passing=true` 40 秒内非空（注册成功 ≠ 能被发现）；`/actuator/health/readiness` 可访问且 `UP` |
| `configReloadsAfterKvChange` | 改 KV 后 30 秒内 `/config` 变成新值，无需重启 |
| `consulOutageDoesNotTakeInstanceOutOfService` | 冻结 Consul（`docker pause`）：`/actuator/health/readiness` 仍 200 且 `UP`；`/actuator/health` 5 秒内不返回（`HttpTimeoutException`）；解冻后 30 秒内配置自动刷回 |

IT 侧三个坑：`@DynamicPropertySource` 注入的属性对 `spring.config.import` 不可见（须 `System.setProperty`）；
`ConsulContainer` 不要追加 `withConsulCommand("agent -dev")`，默认已经带了，重复追加会在容器里起第二个 agent；
**注册地址必须是 `host.docker.internal`**（见下面第 10 条），否则健康检查永远 critical。

## 8. 踩过的坑

1. **`consul:localhost:8500` 会让 `spring.cloud.consul.*` 失效。** 实测：改 `spring.cloud.consul.port=18500` 后请求仍打 `8500`，健康检查和注册全部失败。改成 `consul:` 才由 `spring.cloud.consul.port` 控制。
2. **`@DynamicPropertySource` 对 `spring.config.import` 无效。** 它通过 `ApplicationContextInitializer` 注入，而 config data 在 `EnvironmentPostProcessor` 阶段就解析完了。症状是 `config data resource ... cannot be found`，看起来像 KV 没数据，其实是连到了错误的地址。测试里必须用 `System.setProperty`（优先级高于 `application.yml`）。见 `AbstractConsulIntegrationTest`。
3. **`ConsulContainer.withConsulCommand("agent -dev ...")` 会起两个 agent。** 容器默认命令已经带 `agent -dev -client 0.0.0.0`，再追加一次报 `listen tcp 127.0.0.1:8300: bind: address already in use`。直接用默认构造即可。
4. **`optional:` 会让失败变成静默。** 连不上 Consul 时应用照常启动、`/config` 返回默认值，最容易被当成"功能正常"。
5. **`@RefreshScope` + record 不行。** `@RefreshScope` 靠 CGLIB 代理，record 是 final 类。需要热更新的 Bean 用普通类。
6. **service check 指向 `/actuator/health` = 自我引用，而且它是"挂住"不是"变红"。** 聚合健康里包含 consul 组件，
   Consul 抖动时所有实例同时 critical，发现列表被清空。实测更糟：`ConsulHealthIndicator` 没有自己的超时，
   `docker pause` 掉 Consul 后 `/actuator/health` **60 秒都不返回**（不是快速 503）——Consul 的检查 10 秒一轮，
   结果就是每一轮都超时，实例始终 critical。用 `/actuator/health/readiness`（同一个时刻它 0 秒返回 200 `UP`，
   因为这个分组只反映"进程能接流量"），并打开 `management.endpoint.health.probes.enabled`，
   否则该路径 404、实例永远 critical。这条现在由 IT 的 `consulOutageDoesNotTakeInstanceOutOfService` 守着。
7. **没有 `health-check-critical-timeout` 就会留死实例。** `instance-id` 是随机 UUID，`kill -9` / 断电时无人注销，旧条目永久占位，客户端按 passing 过滤仍会选中它。设 `1m` 让 Consul 自己摘。
8. **Consul 的 agent API 不回显检查定义。** 想从 `/v1/agent/services`、`/v1/agent/checks`、`/v1/health/service` 读出 `Check.HTTP` 或 `DeregisterCriticalServiceAfter` 是读不到的（实测 1.20 三个端点都不给），所以"检查打哪、超时多久"只能在单测里读 `application.yml` 断言，IT 侧退一步验证 readiness 端点真的可用。
9. **dev 模式的 Consul 重启后，客户端会"看不见"KV 更新。** dev 模式数据在内存里，重启后 Raft index 从头开始；
   客户端 `ConfigWatch` 记着重启前的 index，服务端 index 比客户端小时，变更被当成过期响应忽略——表现是
   "删了 KV 值还在、改了 KV 不刷新"，日志里只有一行 `Error querying consul Key/Values`。要么重启应用，
   要么 `POST /actuator/refresh`（这也是 `management.endpoints.web.exposure.include: ...,refresh` 存在的运维意义）。
   测试里模拟"注册中心抖动"必须用 `docker pause` 而不是 `stop`+`start`，原因就是这个 index 回退——
   `AsuraConsulIT` 用的是基类的 `pauseConsul()` / `resumeConsul()`。
10. **在 Docker Desktop 上，注册地址用宿主局域网 IP 会让健康检查永远失败。** IT 里 Consul 跑在容器里，
    它要主动回连宿主的 `<port>/actuator/health/readiness`。不显式指定地址时 Spring Cloud Consul 探测网卡得到
    `192.168.x.x`，而 macOS/Windows 的 Docker Desktop 里**容器访问宿主局域网 IP 是不通的**（实测 `curl` 直接 000，
    访问 `host.docker.internal` 才是 200）。症状很隐蔽：catalog 里注册成功、端口也对，`/v1/health/service?passing=true`
    却是空，`/actuator/health` 一直 `DOWN`。修法是测试基类里设
    `spring.cloud.consul.discovery.hostname=host.docker.internal`（注意是 **`hostname`**，`...discovery.host`
    这个键不存在，设了静默无效）。生产环境注册真实 IP / hostname，不用这个值。
    地址错了的表现是"catalog 里有、端口对、`?passing=true` 空"，所以 IT 除了端口还要断言 `ServiceAddress`——
    只断端口的话这条坑永远不会被测试发现。
11. **测试里每个请求 `HttpClient.newHttpClient()` 会把 Consul 打到限流。** 每次 new 都是一个独立连接池，
    而且从不 `close`，连接全堆在 Consul 侧；攒到上限后 Consul 返回
    `429 Your IP is issuing too many concurrent connections, please rate limit your calls`——正文不是 JSON，
    下一步 `readValue` 抛的是 `Unrecognized token 'Your'`，看着像"JSON 解析出错"，实际是测试自己把连接打满了。
    两处一起改：客户端提成静态常量复用；`get()` 里补状态码检查，非 2xx 直接把状态码和正文抛出来。
    遗留的一处（`consulOutageDoesNotTakeInstanceOutOfService` 为"短超时"又 new 了一个）已清掉：真正生效的是
    **请求级** `.timeout(5s)`，`connectTimeout` 对一个已经连通的 localhost 没有意义，多 new 一个只是又开一个
    永不关闭的连接池。至此本模块 `check-test-hygiene.sh` 零命中。
