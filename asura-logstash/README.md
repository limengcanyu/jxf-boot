# asura-logstash

把日志以 JSON 发到 Logstash（TCP），顺带演示 MDC 里的 traceId 怎么变成可搜索的字段。

## 1. 这个模块解决什么问题

Spring Boot 默认往控制台打人类可读的文本，ELK 那边要的是结构化 JSON。`logstash-logback-encoder` 提供 `LogstashEncoder`，把一条日志编码成一行 JSON：

```json
{"@timestamp":"2026-12-10T17:14:55.464+08:00","@version":"1","message":"第 1 / 2 条日志","logger_name":"org.asura.logstash.LogstashController","thread_name":"http-nio-8154-exec-1","level":"WARN","level_value":30000,"traceId":"ef33b9a6a4024919"}
```

`traceId` 来自 MDC，作为**顶层字段**输出——不是拼进 message。这样 Logstash 里可以直接 `traceId: "ef33b9a6a4024919"` 检出整条链路的日志。

## 2. 运行

默认 `dev` profile：只打控制台，**不连 Logstash**。

```bash
mvn -pl asura-logstash -am clean package -DskipTests=true
java -jar asura-logstash/target/asura-logstash-1.6.11-SNAPSHOT.jar
```

端口 8154，试一下：

```bash
curl "http://localhost:8154/printLog"                    # 一条 INFO
curl "http://localhost:8154/printLog?level=warn&count=3" # 三条 WARN
```

要真的发到 Logstash：

```bash
PROFILE=prd LOGSTASH_HOST=10.0.0.7 LOGSTASH_PORT=5000 \
  java -jar asura-logstash/target/asura-logstash-1.6.11-SNAPSHOT.jar
```

不想装 Logstash 也能验证，随便起个 TCP 端口就行：

```bash
python3 -c "import socket;s=socket.socket();s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1);s.bind(('127.0.0.1',15600));s.listen(1);c,_=s.accept();print(c.makefile().readline())"
```

## 3. 接口

| 方法 | 路径 | 参数 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/printLog` | `level`（默认 `info`）、`count`（默认 `1`，1~1000） | 打 `count` 条指定级别的日志，返回本次 traceId 与实际写出的条数 |
| `GET` | `/actuator/health` | - | 聚合健康：Logstash 断了就是 **503**，给监控看 |
| `GET` | `/actuator/health/liveness`、`/readiness` | - | 探针组：只含存活状态，**不含 logstash**，给编排系统看 |

```bash
curl "http://localhost:8154/printLog?level=warn&count=2"
# {"level":"WARN","count":2,"written":2,"traceId":"ef33b9a6a4024919"}
```

返回的 `traceId` 就是写进 MDC 的那个值。拿到 Logstash 里搜它，能捞出同一次请求的所有日志。

`written` 是**实际写出去的条数**，不等于 `count` 时说明这个级别被运行时 level 过滤了：

```bash
curl "http://localhost:8154/printLog?level=trace&count=3"
# {"level":"TRACE","count":3,"written":0,"traceId":"e41dc18467ae4664"}
```

非法级别、`count` 越界都返回 **400**，并且 `detail` 里写清原因与可用值：

```json
{"detail":"不支持的日志级别：verbose，可用 trace/debug/info/warn/error","status":400,"title":"请求不合法"}
```

## 4. 类与约定

| 文件 | 职责 |
| --- | --- |
| `AsuraLogstashApplication` | 启动类 |
| `LogstashController` | `/printLog`：选级别、写 MDC、返回 traceId |
| `logstash.xml` | 只定义 `LOGSTASH` appender，不定义 root |
| `logback-spring-dev.xml` | 只挂 CONSOLE |
| `logback-spring-prd.xml` | 挂 CONSOLE + LOGSTASH |
| `health/LogstashHealthIndicator` | `/actuator/health` 里的 `logstash` 组件：没启用 / 连不上 / 已连接 |
| `web/exception/ApiExceptionHandler` | RFC 9457 出口：4xx 中文 + 业务 reason 进 `detail` |

约定：

- **appender 定义和 root 绑定分开**。`logstash.xml` 里没有 `<root>`，挂不挂由 profile 决定——这样"要不要发 Logstash"是显式选择，不是靠地址填错碰运气；
- **地址只从环境变量来**，默认 `localhost:5000`。不要在 XML 里写具体 IP；
- **`dev` 是默认 profile**。本地起服务不该因为连不上 Logstash 而刷一堆重连日志；
- **MDC 键名用 `traceId`**，与 `asura-*` 其他模块保持一致。

## 5. 关键实现说明

**`base.xml` 不用了。** Boot 4 的 `org/springframework/boot/logging/logback/base.xml` 注释里自己写着"为兼容 Boot 1.1 而保留"，它除 CONSOLE 外还挂一个 FILE appender 往 `${java.io.tmpdir}/spring.log` 写。原来 dev/prd 都 include 它，然后又在自己的 `<root>` 里只写 CONSOLE——FILE 被覆盖掉，等于引入了一个用不上的 appender。现在直接用 `defaults.xml` + `console-appender.xml`。

**`reconnectionDelay` 从默认 30 秒改成 5 秒。** 默认值在调试时太长：Logstash 没起来要先等半分钟才重连，容易误判成"日志丢了"。

**接口默认打 INFO 而不是 DEBUG。** 原来只有一句 `log.debug(...)`，而 root level 是 INFO，接口返回 200、日志里什么都没有——这个模块唯一的功能从来没跑通过，而且看不出来。默认 INFO 至少让人一敲就能看到效果。

**`count` 有上限。** 不然 `/printLog?count=100000000` 就是一个免费的日志炸弹。

**接口如实报告 `written`，不是把 `count` 原样回给你。** 上一版修掉了"默认打 DEBUG 但 root 是 INFO"这个坑，只修了默认值——显式传 `level=trace` 时接口照样返回 `count=5`，而 prd 的 `org.asura.logstash: info` 让这 5 条一条都出不去。现在每条写入前先问 `logger.isTraceEnabled()` 之类的开关，累计真正写出的条数。`written < count` 不是错误（级别过滤是运行时行为），但调用方必须看得见。

**参数类型错的 400 要点名是哪个参数。** `count=abc` 原来回的是"请求无法处理，请检查请求参数"——调用方不知道自己哪里写错了，也不知道该填什么。现在 `MethodArgumentTypeMismatchException` 单独一条分支：`参数 count 的值 "abc" 不合法，需要 int`；框架没给目标类型时退回"正确类型"，不把 `null` 拼进文案。

**400 的中文原因要进响应体。** `ResponseStatusException` 的 reason 只存在 message 里，默认 `server.error.include-message=never` 让它一个字都到不了客户端——调用方拿到 `{"error":"Bad Request"}`，既不知道错在哪，也不知道能用哪些值。现在统一走 RFC 9457：业务抛的 `ResponseStatusException` 保留 `detail`，框架抛的 404/405/406/415 换成中文并按需带上"可用方法 / 可用类型"。

**聚合健康和探针组得分家。** `logstash` 组件挂在聚合上，管道一断 `/actuator/health` 就 503——这是对的，监控要看得见。但编排系统拿这个接口当"重启我"的信号：日志发不出去 → 实例被重启 → 重启期间日志继续丢 → 起来还是连不上，循环放大。所以 `management.endpoint.health.probes.enabled: true` 并显式把 `liveness` / `readiness` 组限定成 `livenessState` / `readinessState`，探针打 `/actuator/health/liveness`，聚合留给监控与告警。实测同一次故障：聚合 503 + `"reason":"没有连上任何 Logstash 节点，日志正在丢弃"`，liveness/readiness 都是 200 `{"status":"UP"}` 且不含 `logstash`。

**健康检查要看通道，不是只看进程。** 整改前 `/actuator/health` 恒为 `UP`：Logstash 端口根本不通、日志全丢，健康检查照样是绿的。排查线上问题时最怕"日志里什么都没有，但一切显示正常"。`LogstashHealthIndicator` 从 `LoggerContext` 按名字取 `LOGSTASH` appender，用 `getConnectedDestination()` 判断是否真连上：没挂 appender（dev）→ `UP` + `enabled:false`；挂了没连上 → `DOWN` + 目标地址与重连间隔；连上 → `UP` + 当前地址。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8154` | HTTP 端口 |
| `PROFILE` / `spring.profiles.active` | `dev` | `dev` 只打控制台，`prd` 额外发 Logstash |
| `LOGSTASH_HOST` | `localhost` | Logstash 地址 |
| `LOGSTASH_PORT` | `5000` | Logstash TCP 端口 |
| `logging.level.org.asura.logstash` | dev `debug` / prd `info` | 本模块日志级别；`trace` 会被它过滤，`written` 会如实变小 |
| `management.endpoint.health.show-details` | `always` | 示例模块：把 `logstash` 组件的 detail 露出来 |
| `management.endpoint.health.probes.enabled` | `true` | 打开 `liveness` / `readiness` 组 |
| `management.endpoint.health.group.liveness.include` | `livenessState` | 探针组只含存活状态，**不含 logstash** |
| `management.endpoint.health.group.readiness.include` | `readinessState` | 同上 |

## 7. 测试

```bash
# 41 条单元（含真起 Tomcat 的接口测试）
mvn -pl asura-logstash -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o

# 8 条集成
mvn -pl asura-logstash -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

行覆盖 **120/120 = 100%**，分支 56/56，方法 24/24。

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `LogstashEncoderTest` | 3 | 编码结果是一行 JSON、字段名是 Logstash 认识的（`@timestamp`/`level`/`level_value`/`logger_name`）、MDC 是顶层字段、异常进 `stack_trace` 而不是拼进 message |
| `LogstashControllerTest` | 15 | 接口契约：默认 INFO 且返回 16 位 traceId、五个级别都能打、大小写不敏感、`Level.parse` 会 trim 且非法值报 400 并列出可用级别、count 越界 400 且说明区间、每条请求 traceId 不同、`written` 在过滤时是 0、404/405 中文信封 |
| `LogstashHealthIndicatorTest` | 7 | 没挂 appender（UP + `enabled:false`）、端口不通（DOWN + 目标地址）、真连上（UP + 地址）、appender 未 start（DOWN）、类型不对（DOWN）、没有 LoggerContext（UNKNOWN）、无参构造走全局 context |
| `ApiExceptionHandlerTest` | 11 | 业务 reason 进 `detail`、415 列出可用类型、406 显式 `problem+json`、405 有/无可用方法两种文案、**参数类型错点名参数与值（含框架没给目标类型时）**、未知 4xx 与 5xx 的兜底、已存在的 `ProblemDetail` 复用、`headers` 为 null 不 NPE、`IllegalStateException` 兜成 500 |
| `AsuraLogstashApplicationTest` | 2 | 注解与实例化、`main` 委托 `SpringApplication.run` |
| `LogstashAppenderIT` | 2 | 开一个真 `ServerSocket` 当 Logstash，加载 `logstash.xml`，断言 JSON 真的发出来了（含 `traceId`）；地址配置不合法时 appender 不会"看起来挂上了" |
| `LogstashProfileIT` | 3 | dev 只挂 CONSOLE 不挂 LOGSTASH；prd 两个都挂；prd 下日志真的发到 `LOGSTASH_PORT` 指向的端口 |
| `LogstashHealthGroupsIT` | 3 | prd + 端口不通：聚合 503 且 detail 说"日志正在丢弃"；同一次故障里 `liveness` / `readiness` 都是 200 `UP` 且不含 `logstash` |

`LogstashAppenderIT` 不依赖 Logstash 容器——`LogstashTcpSocketAppender` 要的只是一个能收字节的 socket。这是这个模块最该有的测试：地址拼错时 appender 会静默失效，只有真发一次才知道。

`LogstashProfileIT` 守的是"要不要发 Logstash 由 profile 决定"这个设计：dev 不挂 appender，所以本地跑不会因为连不上 Logstash 而丢日志；prd 挂上，且真的发得出去。

## 8. 踩过的坑

1. **`LOGSTASH_HOST = ${DOCKER_HOST:-192.168.193.138}` 是个定时炸弹。** `DOCKER_HOST` 的值形如 `tcp://127.0.0.1:2375`，拼出来是 `tcp://127.0.0.1:2375:5000`，appender 报 `Invalid destination ... unparseable port`，随后直接 `No destination was configured` —— **appender 整个废掉，一条日志都发不出去，而应用照常启动**，只有启动时一行 ERROR。任何在 Docker/CI 环境（`DOCKER_HOST` 常被设置）里跑这个模块的人都会中招。
2. **默认地址写死内网 IP。** `192.168.193.138` 是作者自己的内网地址，别人跑起来必然 `Connect timed out`，每 25 秒重连一次刷屏。
3. **`spring.profiles.active: prd` 硬编码。** 默认就启用发 Logstash 的配置，本地起服务第一件事就是连不存在的地址。
4. **`logging.level.com.spring.boot: debug` 包名不存在。** 想开本模块的 DEBUG 却写成别人的包，于是 `/printLog` 的 `log.debug` 永远不输出。正确是 `org.asura.logstash`。
5. **`@RequestMapping("/printLog")` 不限方法。** POST/PUT/DELETE 全都能进来打日志。用 `@GetMapping` 明确。
6. **`application.yml` 没有 `server.port`。** 落回 8080，和 `asura-admin` 撞。
7. **`ResponseStatusException` 的 reason 不会自动进响应体。** 它只在 `getMessage()` 里，而 Spring Boot 默认 `server.error.include-message=never`。不写 advice 的话，业务精心写的"可用级别列表"永远到不了客户端，返回的只有 `{"error":"Bad Request"}`。
8. **框架异常的 `ProblemDetail.detail` 是英文，会顶掉你的中文。** `NoResourceFoundException` / `HttpRequestMethodNotSupportedException` 都实现了 `ErrorResponse`，`getBody().getDetail()` 分别是 `No static resource nope.` 与 `Method 'POST' is not supported.`。写 advice 时如果"detail 非空就保留"，英文原话会原样漏出去；必须区分"业务抛的 `ResponseStatusException`（保留）"和"框架异常（覆盖成中文）"。
9. **Boot 4 的 `Health` 换了包。** `org.springframework.boot.actuate.health.Health` 在 Boot 4 拆到了 `spring-boot-health`，新包是 `org.springframework.boot.health.contributor`（`Health`、`HealthIndicator`、`Status` 都在这里）。
10. **新建 `LoggerContext` 没有 MDCAdapter。** 单元测试里自己 new 一个 `LoggerContext` 去编码日志时，`LogstashEncoder` 读 MDC 会 NPE（`mdcAdapter is null`）。要么 `ctx.setMDCAdapter(new LogbackMDCAdapter())`，要么直接 `event.setMDCPropertyMap(...)`。

12. **把"依赖是否可达"放进聚合健康，等于给编排系统装了个重启开关。** Logstash 断开时 `/actuator/health` 是 503；k8s 的 liveness 探针如果打这个地址，就会在日志管道故障时反复重启实例——日志丢得更多。探针要用 `liveness`/`readiness` 组（只含存活状态），聚合健康留给监控。`LogstashHealthGroupsIT` 把这条分工钉住了。
13. **`count=abc` 的 400 只说"请求无法处理"。** 参数类型转换失败在 Spring 里是 `MethodArgumentTypeMismatchException`，默认 detail 是英文原话，被"统一成中文"时又容易被兜底文案吞掉——调用方拿到的 400 里既没参数名也没错误值。要单独一条分支把 `getName()` / `getValue()` / `getRequiredType()` 拼出来。
