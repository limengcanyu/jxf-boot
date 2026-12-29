# asura-hazelcast

用 Hazelcast 5.7 演示"真正的分布式内存"：同一个计数器，A 节点自增、B 节点立刻读到同一个值，响应里带节点标识——值相同、`member` 不同，才算证明这是分布式而不是两个各写各的进程。

整改前这个模块叫 `spring-boot-hazelcast`，接口是 `/math/computePiDecimal`，实体是 `int result = i + 1`：既不算圆周率，也不跨节点，只是往本地 map 塞个数用 `System.out` 打出来。看起来像分布式演示，实际证明不了任何分布式语义。

## 1. 这个模块解决什么问题

Hazelcast 这类内存数据网格的价值全在"多进程共享同一份数据"。但这个价值极容易伪造成功：

- 单机配置（`tcp-ip.enabled: false`、`multicast.enabled: false`）下，每个进程是**独立集群**，成员数永远是 1；
- 两个进程各写自己的 `IMap`，接口都返回 200，日志都很正常；
- 唯一的破绽是"B 读不到 A 写的值"，而如果没人跨节点读，这个破绽永远暴露不了。

所以模块刻意做成三个入口：单机跑通接口（8180），双节点验证分布式（8181 + 8182）。不加双节点，这个模块就不该存在。

同时它还把 Boot 4 的一个变化讲清楚：`HazelcastAutoConfiguration` 已经从 `spring-boot-autoconfigure` 里拆出去了，少引一个 `spring-boot-hazelcast` 就是启动报 `No qualifying bean of type HazelcastInstance`。

## 2. 运行

### 单机（8180）

```bash
mvn -pl asura-hazelcast -am -DskipTests=true clean package
java -jar asura-hazelcast/target/asura-hazelcast-1.6.10-SNAPSHOT.jar
```

集群名 `asura-single`，成员数 1，用 `config/my-hazelcast.yaml`。这个入口只用来确认"接口通、自动配置通"。

### 双节点（8181 + 8182）

一个 jar 里打包了 3 个启动类，`spring-boot-maven-plugin` 的 `repackage` 只认主类 `AsuraHazelcastApplication`。要跑 A1/A2 得用 Boot 的 `PropertiesLauncher` 指定 `loader.main`：

```bash
JAR=asura-hazelcast/target/asura-hazelcast-1.6.10-SNAPSHOT.jar

java -Dloader.main=org.asura.hazelcast.AsuraHazelcastApplicationA1 \
     -cp $JAR org.springframework.boot.loader.launch.PropertiesLauncher &

java -Dloader.main=org.asura.hazelcast.AsuraHazelcastApplicationA2 \
     -cp $JAR org.springframework.boot.loader.launch.PropertiesLauncher &
```

两个节点共用 `config/my-hazelcast-cluster.yaml`：集群名 `asura-cluster`，Hazelcast 端口 5701 起、`auto-increment` 顺延，`tcp-ip` 的 `member-list` 同时列出 5701 和 5702。

**启动顺序不重要**，先起的那个会在成员发现上重试，后起的连上就组集群。

启动完成后确认组上了：

```bash
curl -s localhost:8181/api/cluster
# {"cluster":"asura-cluster","size":2,"local":"2afc91ab","members":["/127.0.0.1:5702","/127.0.0.1:5703"]}
```

`size` 是 2 才算成功。如果是 1，两个进程各自活着但没连上，回第 8 节看端口。

> 上面 `members` 显示 5702/5703 而不是 5701/5702，是因为本机 5701 被另一个进程占着，`auto-increment` 顺延了。这是正常行为，不是配置错误。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `POST /api/counters/{name}/increment` | 自增并返回新值 |
| `GET /api/counters/{name}` | 读当前值，不存在返回 0 |
| `DELETE /api/counters/{name}` | 清零（key 已存在则置 0，不存在则什么都不做；两种情况都返回 `value: 0`） |
| `GET /api/counters` | 全部计数器快照 |
| `GET /api/cluster` | 集群名、成员数、本节点 id、成员地址 |
| `GET /actuator/health` | 健康检查 |

跨节点验证——这是模块的核心证据：

```bash
# A1 上加两次
curl -s -X POST localhost:8181/api/counters/demo/increment
# {"name":"demo","value":1,"member":"2afc91ab","cluster":"asura-cluster"}
curl -s -X POST localhost:8181/api/counters/demo/increment
# {"name":"demo","value":2,"member":"2afc91ab","cluster":"asura-cluster"}

# A2 上读，值是 2，但 member 变成了另一个
curl -s localhost:8182/api/counters/demo
# {"name":"demo","value":2,"member":"e86f5172","cluster":"asura-cluster"}

# A2 再加一次，A1 立刻看到 3
curl -s -X POST localhost:8182/api/counters/demo/increment
# {"name":"demo","value":3,"member":"e86f5172","cluster":"asura-cluster"}
curl -s localhost:8181/api/counters/demo
# {"name":"demo","value":3,"member":"2afc91ab","cluster":"asura-cluster"}
```

`member` 是成员 UUID 前 8 位。**值相同、member 不同**这九个字就是"分布式成立"的判据。

## 4. 类与约定

```
org.asura.hazelcast
├── AsuraHazelcastApplication        单机（8180），repackage 主类
├── AsuraHazelcastApplicationA1      双节点 1（8181），setAdditionalProfiles("a1")
├── AsuraHazelcastApplicationA2      双节点 2（8182），setAdditionalProfiles("a2")
├── controller/CounterController     计数器接口，每个方法显式声明 method
├── controller/ClusterController     集群视图，只经 CounterService 读
├── dto/CounterResponse              name / value / member / cluster
├── dto/ClusterResponse              cluster / size / local / members
└── service/CounterService           IMap + merge，唯一的分布式状态入口
```

约定：

- **所有分布式状态只经 `CounterService`**，controller 不直接碰 `HazelcastInstance`。这样"哪些数据在集群里"只有一处可查。
- **DTO 用 record**。Boot 4 默认 Jackson 3，在 `-parameters` 下会优先用全参构造器，`@Data` 类的字段初始值会全丢。
- **A1/A2 用 `setAdditionalProfiles`**，不用 `System.setProperty("spring.profiles.active", ...)`：后者改的是 JVM 全局属性，同一个 JVM 里跑两个上下文时会互相污染。
- map 名 `CounterService.MAP_NAME` 是常量，因为它会进 Hazelcast 的分布式对象命名空间，两个节点必须完全一致。

## 5. 关键实现说明

**自增用 `merge` 而不是"读-加-写"。** `IMap.merge(k, 1L, Long::sum)` 在分区线程上原子执行；`get` 出来 `+1` 再 `set` 回去是典型的 check-then-act，两个节点并发时必然少加。`ClusterShareIT` 里两个节点各加 100 次、断言结果必须是 200，就是为了钉住这条。

**清零不是 `remove`，也不是 `set(name, 0L)`。** `remove` 之后 `get` 返回 `null`，接口得额外处理"不存在"和"值为 0"两种状态；而 `set(name, 0L)` 会把**从未存在**的计数器写出来——`DELETE /api/counters/never-used` 之后，两个节点的 `GET /api/counters` 快照里都会多一条 `{"never-used":0}`，"删一个不存在的东西"反而创建了它。现在用 `computeIfPresent(name, (k, v) -> 0L)`：key 在就置 0，不在就什么都不做，DELETE 幂等。

**整个模块原来没有错误信封。** 接口自己的 200 是中文业务数据，框架抛的 404/405/406 却是 Spring 的英文原话——`{"timestamp":..,"status":404,"error":"Not Found","path":..}`，前端按 `error` 判类型得维护两套映射；Hazelcast 一抖动（成员掉线、实例已关闭、操作超时）直接 500，调用方看到的是"服务端有 bug"，实际是"过一秒重试就好"。现在 `ApiExceptionHandler` 统一出 RFC 9457：404「接口不存在」/405「请求方法不支持」/406「不支持的响应类型」都带可操作信息（哪个方法不支持、能返回哪些类型），集群侧异常回 503 + `Retry-After: 1` + `reason` 是异常简名。

**集群视图下沉到 service。** `ClusterController` 以前直接注入 `HazelcastInstance`，成员 id 的 `substring(0, 8)` 在它和 `CounterService.localMemberId()` 里各写一份——改一处忘另一处，响应里的 `local` 和 `member` 就对不上。现在 controller 只调 `clusterName()` / `memberCount()` / `localMemberId()` / `memberAddresses()`。

**成员数是唯一的分布式体检项。** `GET /api/cluster` 的 `size` 为 1 时，不管其他接口多正常，都说明集群没组起来。测试里也是先等 `getMembers().size() == 2` 再做数据断言——集群组建是异步的，不等就断言必然 flaky。

**三个启动类是刻意的。** 一个 jar 要能扮演两个节点，只能有多个入口。代价是测试里所有 `@SpringBootTest` 必须显式写 `classes = AsuraHazelcastApplication.class`，否则报 "Found multiple @SpringBootConfiguration annotated classes"。

**Boot 4 的拆包。** `spring-boot-hazelcast` 是独立模块，只引 `hazelcast` + `hazelcast-spring` 不够——`spring.hazelcast.config` 没人读，`HazelcastInstance` 也不会成为 bean。

## 6. 配置项

| 位置 | 键 | 值 | 说明 |
| --- | --- | --- | --- |
| `application.yaml` | `server.port` | 8180 | 单机入口 |
| | `spring.hazelcast.config` | `classpath:config/my-hazelcast.yaml` | 单机集群配置 |
| `application-a1.yaml` | `server.port` | 8181 | 双节点 1 的 HTTP 端口 |
| | `spring.hazelcast.config` | `classpath:config/my-hazelcast-cluster.yaml` | 与 A2 共用 |
| `application-a2.yaml` | `server.port` | 8182 | 双节点 2 的 HTTP 端口 |
| `config/my-hazelcast.yaml` | `cluster-name` | `asura-single` | 不加入任何集群 |
| | `join.tcp-ip.enabled` | `false` | 不探测 |
| | `join.multicast.enabled` | `false` | 不组播 |
| | `map.default.backup-count` | `0` | 单机没有第二个成员可放备份 |
| `config/my-hazelcast-cluster.yaml` | `cluster-name` | `asura-cluster` | 两个节点必须相同 |
| | `network.port` | `5701`，`auto-increment: true`，`port-count: 100` | 被占就顺延 |
| | `join.tcp-ip.member-list` | `127.0.0.1:5701`、`127.0.0.1:5702` | 显式列成员 |
| | `map.default.backup-count` | `1` | 一个节点挂了数据还在另一个上 |

`com.hazelcast` 的日志级别压到 `WARN`：默认 INFO 在双节点下会刷几十行成员发现与迁移日志，盖住应用自己的输出。

## 7. 测试

```bash
# 单元：25 条（行覆盖 84/84 = 100%，分支 17/18，方法 32/32，类 9/9）
mvn -B -pl asura-hazelcast -am test

# 集成：6 条（surefire 默认排除 *IT.java，必须走 verify + integration profile）
mvn -B -pl asura-hazelcast verify -Pintegration
```

| 测试 | 条数 | 形态 | 覆盖什么 |
| --- | --- | --- | --- |
| `CounterServiceTest` | 6 | 纯单元，编程式配置起一个 Hazelcast 实例 | 自增从 1 开始、不存在读 0、清零后读 0、清零不创建不存在的 key、快照、单机集群视图 |
| `CounterControllerTest` | 9 | `@SpringBootTest` + MockMvc | 接口契约、快照接口、405 中文信封、未知计数器返回 0、404/406 中文信封、DELETE 幂等 |
| `AsuraHazelcastApplicationTest` | 3 | 纯单元 | 主类注解、构造器、`main` 原样委托 |
| `AsuraHazelcastNodeApplicationsTest` | 4 | 纯单元，`mockConstruction` 拦 `SpringApplication` | A1/A2 各自追加 `a1`/`a2` profile、args 原样传给 `run`、两节点各建各的实例 |
| `HazelcastContextIT` | 3 | `@SpringBootTest` 真上下文 | 配置文件被加载（集群名是 `asura-single`）、计数真的落进 IMap、单机成员数为 1 |
| `ClusterShareIT` | 3 | 编程式起两个实例 | 两成员集群、A 写 B 读、`merge` 原子性（100 + 100 = 200） |
| `ApiExceptionHandlerTest` | 3 | `@SpringBootTest` + `@MockitoBean CounterService` | Hazelcast 实例已关闭回 503（带 `Retry-After`）、415 分支列出可用类型、4xx/5xx 兜底分支 |

两个节点启动类用 `mockConstruction(SpringApplication.class)` 在"真启动"之前拦下来：
断言 `setAdditionalProfiles("a1"/"a2")` 被调用、`run(args)` 收到原样的 args。真跑起来会去抢 5701/5702，
在开发机上就是在和用户自己起的进程抢端口；而这条断言恰好也是"别改回
`System.setProperty("spring.profiles.active", ...)`"的守卫——那种写法在同 JVM 里跑两个节点会互相覆盖。

`ClusterShareIT` 用端口段 **68xx**、`CounterServiceTest` 用 **67xx**，都关掉组播和 TCP-IP 发现，集群名带随机 UUID。目的只有一个：测试不能去抢本机真在跑的 5701/5702，否则谁先跑谁成功、后跑的失败，属于最难查的一类 flaky。

## 8. 踩过的坑

**改了配置却还是 8080。** 删掉 `application.properties` 后只跑 `mvn package`，`target/classes` 里那份旧的还在，Boot 会同时加载 `.properties` 和 `.yaml`，properties 里的 `spring.profiles.active=dev` 又激活了 `application-dev.properties`，最后 `server.port` 是 8080 而不是 8180，报 "Port 8080 already in use"。删资源文件后必须 `mvn clean`。

**多个 `@SpringBootApplication` 让测试起不来。** 报 "Found multiple @SpringBootConfiguration annotated classes"，不是配置错，是模块里本来就有三个入口。测试统一写 `@SpringBootTest(classes = AsuraHazelcastApplication.class)`。

**只引 `hazelcast` + `hazelcast-spring` 会启动失败。** Boot 4 把 `HazelcastAutoConfiguration` 移到了独立的 `spring-boot-hazelcast`，少了它 `spring.hazelcast.config` 没人读，注入 `HazelcastInstance` 直接报找不到 bean。

**`size` 永远是 1。** 单机配置下两个进程是两个集群，接口全 200，日志全正常。判据只有 `GET /api/cluster` 的 `size`，所以这个模块必须有双节点入口，否则演示没有意义。

**Hazelcast 端口不是固定的。** `auto-increment` 开启后，5701 被占就顺延，`members` 里看到 5702/5703 是正常的。`member-list` 不必列全每个实际端口——只要有一方能连上对方就能组集群，但列得全一点更稳。日志里那句 `Some of the ports seem occupied!` 是顺延提示，不是错误。

**`HazelcastInstanceNotActiveException` 不是 `HazelcastException`。** 它虽然叫这个名字，但 `extends IllegalStateException`，和 `com.hazelcast.core.HazelcastException` 没有任何继承关系。`@ExceptionHandler(HazelcastException.class)` 接不住"实例已关闭"这条最常见的抖动，异常会一路穿到容器变成 500——单测里就是这么撞上的（`ApiExceptionHandlerTest` 第一次跑直接报 `ServletException`）。必须两个类型一起列。可重试的 `RetryableHazelcastException` / `TargetDisconnectedException` / `OperationTimeoutException` 都在 `HazelcastException` 之下，已覆盖。

**`kill` 杀不掉进程。** 本机是 macOS，`java` 进程在 `kill -9` / `pkill` 后仍占着端口。用 `python3 -c "import os,signal; os.kill(<pid>, 9)"` 才干净，之后用 `lsof -nP -iTCP:<port> -sTCP:LISTEN` 复核。
## 9. 排查表

按顺序查，第一个不通过的就停下，不要往下走。

| 症状 | 原因 | 处理 |
| --- | --- | --- |
| 启动报 `Port 8080 was already in use`，明明 yaml 里写的 8180 | `target/classes` 里残留旧的 `application.properties` / `application-dev.properties`，dev profile 把 `server.port` 覆盖回 8080 | `mvn clean package`。删过资源文件就必须 clean |
| 启动报 `No qualifying bean of type 'com.hazelcast.core.HazelcastInstance'` | 少了 `spring-boot-hazelcast` 依赖 | 确认 pom 里有这个依赖，只有 `hazelcast` + `hazelcast-spring` 不够 |
| 启动报 `Found multiple @SpringBootConfiguration annotated classes` | 模块里 3 个 `@SpringBootApplication`，测试没指定 | `@SpringBootTest(classes = AsuraHazelcastApplication.class)` |
| `GET /api/cluster` 的 `size` 是 1 | 两个节点没连上：用了单机配置、集群名不一致、或 member-list 指错端口 | 两边都必须加载 `my-hazelcast-cluster.yaml`、`cluster-name` 都是 `asura-cluster`；看日志 `Node could not join cluster at node:` 后面的原因 |
| 日志出现 `the target cluster has a different cluster-name` | 5701 上跑着另一个集群（比如单机实例），A1 顺延到 5702 后去连 5701 被拒 | 正常现象，会继续找其他成员。把 5701 上的旧进程停掉更干净 |
| `members` 显示 5702/5703，不是 5701/5702 | 5701 被占，`auto-increment` 顺延 | 正常。`member-list` 只要包含其中任意一个实际端口就能连上 |
| 两个节点 `size` 都是 2，但 A2 读不到 A1 写的值 | 两个 map 名不一致，或一边用了不同的 `map.default` 配置 | map 名必须是 `CounterService.MAP_NAME`（`counters`）；确认两边加载同一份集群 yaml |

一条命令冒烟（服务在 8180 时）：

```bash
curl -s localhost:8180/api/cluster && \
curl -s -X POST localhost:8180/api/counters/smoke/increment && \
curl -s localhost:8180/api/counters/smoke && \
curl -s -X DELETE localhost:8180/api/counters/smoke && \
curl -s localhost:8180/api/counters
```

期望依次是 `size:1`、`value:1`、`value:1`、`value:0`、`{"smoke":0}`。最后一步是这次整改的判据：`DELETE` 之后快照里只该留已经存在的 key，不该因为删一个不存在的名字而多出条目。
