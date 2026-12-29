# asura-arthas

**一个"等着被诊断"的普通服务**。模块本身不提供诊断能力——`arthas-spring-boot-starter` 负责把 agent attach 进 JVM；
这里提供的是**被诊断对象**：一个有真实调用链、有慢路径、有异常分支的订单定价服务，外加一份可以直接照抄的命令清单。

这个模块要回答的问题是：**线上出问题时，怎么在不重启、不改代码的前提下看清"谁慢、谁调了谁、参数是什么"**。
所以它演示的不是"arthas 怎么配"，而是五种命令各自能回答哪个问题：

| 命令 | 回答的问题 | 本模块的靶子 |
| --- | --- | --- |
| `sc -d` | 这个类从哪个 jar 加载、被什么代理包着 | `PricingService` |
| `tt -t` | 过去这段时间方法被调了几次、每次多久、返回什么 | `PricingService.quote` |
| `trace` | 一次调用里每个子调用各占多少时间 | `quote → simulateLatency / amount / percentOff` |
| `stack` | 这个方法是被谁调的 | `OrderController.quote` |
| `thread -n` | 现在最忙的线程在干什么 | 整个 JVM |

端口 `8091`，启动 4.6 秒，零外部依赖。

## 1. 它演示了什么

业务侧是一个能算清的定价服务：`POST /api/orders/quote` 收若干行订单（sku + 单价分 + 数量），
返回小计、折扣档位、应付和件数。折扣三档：≥3 件 10%、≥5 件 15%、否则 0，金额全程用"分"算，不打折到半分。

诊断侧有两个接口：`GET /api/diagnostics/ping`（靶子，参数少、返回小）和
`GET /api/diagnostics/state`（agent 叫什么、telnet/http 端口在哪、tunnel 有没有配）。

配套钉住的三件事：

- **诊断通道默认不指向任何外部地址**。原配置把 `tunnel-server` 写死成一个公网 IP
  （`ws://47.75.156.201:7777/ws`）、`agent-id` 写死成 `hsehdfsfghhwertyfad`，改成本地 attach 后启动从 9.75s 降到 4.57s。
- **agent 端口只监听 127.0.0.1**。telnet `3658` / http `8563` 都只在本机可达，要远程诊断必须显式配 tunnel server。
- **慢是可复现的**。`asura.arthas-demo.latency-millis` 默认 0，设成 40 后 `trace` 会明确显示
  `simulateLatency` 占了 99% 的耗时——这是"哪个环节慢"最直接的证据。

## 2. 目录结构

```
asura-arthas/src/main/java/org/asura/arthas/
├── AsuraArthasApplication.java     只做 @SpringBootApplication + 注册两个配置类
├── config/
│   ├── ArthasSettings.java         arthas.* 的只读绑定（agent-id / telnet-port / http-port / tunnel-server）
│   └── DemoProperties.java         asura.arthas-demo.latency-millis
├── domain/
│   ├── Money.java                  record，分为单位；plus / times / percentOff（向上取整到分）
│   ├── OrderLine.java              record，sku + 单价 + 数量，构造校验
│   └── Quote.java                  record，小计 / 折扣档位 / 应付 / 件数
├── service/PricingService.java     quote（循环累加）+ discountPercent（纯函数，便于 stack/trace）
└── web/
    ├── OrderController.java        POST /api/orders/quote
    ├── DiagnosticsController.java  GET /api/diagnostics/{ping,state}
    ├── ApiExceptionHandler.java    IllegalArgumentException → 400，字段错误平铺
    └── dto/                        QuoteRequest / QuoteLineRequest / QuoteResponse / PingResponse / DiagnosticsStateResponse
```

`PricingService` 刻意拆成两层：`quote` 循环累加、`discountPercent` 纯函数。
全塞进一个方法里，`trace` 只能看到"整块 84ms"，看不出慢在循环还是慢在规则。

## 3. 启动

```bash
mvn -pl asura-arthas -am -DskipTests package
java -jar asura-arthas/target/asura-arthas-1.6.10-SNAPSHOT.jar
```

```
Arthas agent start success.
Started AsuraArthasApplication in 4.571 seconds
```

演示"慢调用"时用：

```bash
ASURA_DEMO_LATENCY_MS=40 java -jar asura-arthas/target/asura-arthas-1.6.10-SNAPSHOT.jar
```

四个环境变量把配置全部外置，代码里没有一处地址写死：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `ARTHAS_AGENT_ID` | `asura-arthas-demo` | 注册到 tunnel server 后区分实例 |
| `ARTHAS_TELNET_PORT` | `3658` | 命令行端口，只监听 127.0.0.1 |
| `ARTHAS_HTTP_PORT` | `8563` | webconsole 端口，只监听 127.0.0.1 |
| `ARTHAS_TUNNEL_SERVER` | 空 | 空 = 只本地 attach，不对外注册 |
| `ASURA_DEMO_LATENCY_MS` | `0` | 定价循环里每行的可控延迟 |

## 4. 诊断通道在哪

启动后有三处能看到同一个事实：

```bash
curl -s localhost:8091/api/diagnostics/state
# {"applicationName":"asura-arthas","agentId":"asura-arthas-demo","telnetPort":3658,"httpPort":8563,
#  "tunnelServer":null,"tunnelEnabled":false,"latencyMillis":0,"uptimeSeconds":24}

curl -s localhost:8091/actuator/arthas
# {"arthasConfigMap":{"agent-id":"asura-arthas-demo","http-port":"8563","telnet-port":"3658","tunnel-server":""}}

lsof -nP -iTCP:3658 -iTCP:8563 -sTCP:LISTEN
# java ... TCP 127.0.0.1:3658 (LISTEN)
# java ... TCP 127.0.0.1:8563 (LISTEN)
```

连上去：`telnet 127.0.0.1 3658`，或浏览器打开 `http://127.0.0.1:8563`（webconsole）。

## 5. 五条命令与实测输出

先准备一个靶子：

```bash
curl -s -X POST localhost:8091/api/orders/quote -H 'Content-Type: application/json' \
  -d '{"lines":[{"sku":"A-1","unitPriceCents":1999,"quantity":3},{"sku":"B-2","unitPriceCents":500,"quantity":2}]}'
# {"subtotalCents":6997,"subtotalYuan":"69.97","discountPercent":15,"totalCents":5948,"totalYuan":"59.48","itemCount":5}
```

**① 这个类从哪加载**（排查"改了代码没生效"、"被 CGLIB 代理了"）：

```
[arthas@93825]$ sc -d org.asura.arthas.service.PricingService
 class-info        org.asura.arthas.service.PricingService
 code-source       nested:/Users/rock/IdeaProjects/jxf-boot/asura-arthas/target/asura-arthas-1.6.10-SNAPSHOT.jar/!BOOT-INF/classes!/
 simple-name       PricingService
 modifier          public
 annotation        org.springframework.stereotype.Service
 class-loader      +-org.springframework.boot.loader.launch.LaunchedClassLoader @62ee68d8
                   +-jdk.internal.loader.ClassLoaders$AppClassLoader@6d5380c2
 classLoaderHash   62ee68d8

Affect(row-cnt:1) cost in 24 ms.
```

**② 记下最近的调用，事后再翻**（线上不能挂着一堆 watch，`tt` 是先记后看）：

```
[arthas@93825]$ tt -t org.asura.arthas.service.PricingService quote
Press Q or Ctrl+C to abort.
Affect(class count: 1 , method count: 1) cost in 85 ms, listenerId: 1

 IND  TIMESTAMP            COST(ms)  IS-RET  IS-EXP  OBJECT    CLASS           METHOD
 1000 2026-12-09 15:07:08   89.96    true    false   0x22c737  PricingService  quote
```

**③ 一次调用里每层各花多少时间**（这是定位"哪慢"最有用的一条）：

```
[arthas@93825]$ trace org.asura.arthas.service.PricingService quote
`---ts=2026-12-09 15:07:59.280;thread_name=http-nio-8091-exec-4
    `---[84.721405ms] org.asura.arthas.service.PricingService:quote()
        +---[99.17% min=40.121286ms,max=43.90027ms,total=84.021556ms,count=2] PricingService:simulateLatency() #46
        +---[0.02% total=0.018042ms,count=2] OrderLine:amount() #47
        +---[0.01% total=0.010713ms,count=2] Money:plus() #47
        +---[0.02% 0.013865ms ] PricingService:discountPercent() #51
        +---[0.01% 0.00935ms ] Money:percentOff() #52
        +---[0.36% 0.301719ms ] org.slf4j.Logger:debug() #53
```

`simulateLatency` 占 99.17%、84ms——这就是 `ASURA_DEMO_LATENCY_MS=40` × 2 行。
真实场景里这一层换成一次 Redis 或 RPC 调用，同样的输出就能直接指出"慢在哪个下游"。

**④ 谁调了我**（反过来查"这个方法为什么会进来"）：

```
[arthas@93825]$ stack org.asura.arthas.web.OrderController quote
ts=2026-12-09 15:09:30.447;thread_name=http-nio-8091-exec-8
    @org.asura.arthas.web.OrderController.quote()
        at org.springframework.web.method.support.InvocableHandlerMethod.invokeForRequest(InvocableHandlerMethod.java:184)
        at org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.invokeHandlerMethod(RequestMappingHandlerAdapter.java:938)
        ... DispatcherServlet.doDispatch ...
        at org.apache.coyote.http11.Http11Processor.service(Http11Processor.java:411)
```

**⑤ 现在谁最忙**：

```
[arthas@93825]$ thread -n 1
"arthas-command-execute" Id=84 cpuUsage=0.29% deltaTime=0ms time=162ms RUNNABLE
    at java.management@25.0.5/sun.management.ThreadImpl.dumpThreads0(Native Method)
    ...
```

**关于 `watch`**：命令是
`watch org.asura.arthas.service.PricingService quote '{params,returnObj}' -x 2`。
不带表达式时（`watch ... quote`）能正常监听；带花括号表达式时，本机用裸 telnet 脚本注入没能拿到输出
（引号在 telnet 行输入里被吞），建议在 webconsole 里执行。这是本轮的实测结论，不是命令本身的问题。

### 错误响应

统一 RFC 9457 `application/problem+json`，`title` 一律中文——业务错和框架错是同一种语言：

| 场景 | 状态码 | title |
| --- | --- | --- |
| 字段校验失败（`quantity` 为 0、缺 `unitPriceCents`、`{"lines":[]}`） | 400 | 参数校验失败（字段错误平铺成顶层属性） |
| 金额或件数给了小数（`19.99` / `-0.5` / `1.9`） | 400 | 请求体格式错误（平铺 `lines[0].unitPriceCents`） |
| JSON 语法错 | 400 | 请求体格式错误 |
| 领域规则拒绝（在 service 里才发现的问题） | 400 | 请求参数不合法 |
| 未知路径 | 404 | 资源不存在（`detail` 回显路径） |
| 方法不支持（如 `DELETE /api/orders/quote`） | 405 | 请求方法不支持 |
| `Content-Type` 不支持 | 415 | Content-Type 不支持 |
| `Accept` 只接受 `text/plain` | 406 | 无法满足 Accept |
| 未预期异常 | 500 | 服务端错误（只回"服务内部错误"，堆栈进日志） |

三处入口各管一类：`@ExceptionHandler(IllegalArgumentException.class)` 管领域校验、
`handleMethodArgumentNotValid` 管 `@Valid`、`handleHttpMessageNotReadable` 管 JSON 语法与字段类型，
框架自己抛的 404/405/406/415 统一由覆写的 `handleExceptionInternal` 收口。
不覆写 `handleExceptionInternal` 的话，这四类会原样吐英文（`No static resource api/nope.`、
`Method 'DELETE' is not supported.`、`Acceptable representations: [...]`），标题也是 `Not Found` / `Method Not Allowed`；
`handleHttpMessageNotReadable` 不覆写则只回一句 `Failed to read request`，看不出是哪一行的哪个字段错。
406 的错误响应必须显式带 `Content-Type: application/problem+json`，否则 Spring 按客户端的 `Accept` 再协商一次，
协商失败就写出空体——状态码对、一句话都没有。

## 6. 容易踩的坑（全部本轮实测）

1. **默认配置把诊断通道指向了公网**。`tunnel-server: ws://47.75.156.201:7777/ws` + 写死的 `agent-id`：
   既连不上（不可控的第三方地址），又会让同一台 tunnel server 上的实例互相覆盖。启动耗时 9.75s 里有一大截花在这上面，
   去掉后 4.57s。
2. **starter 没有 `arthas.enabled` 开关**。它的 `spring-configuration-metadata.json` 里只有
   `agent-id / app-name / command-locations / disabled-commands / home / http-port / ip / password / telnet-port / tunnel-server` 等。
   测试里要关掉只能 `spring.autoconfigure.exclude` 排除 `ArthasConfiguration` **和** `ArthasEndPointAutoConfiguration`
   两个类——只排前一个，端点还在找配置。
3. **不要直接注入 starter 的 `ArthasProperties`**：它是可变 POJO，元数据里没有默认值，读出来一片 null；
   而且一旦在测试里排除了自动配置，这个 bean 就不存在了。自己声明 `@ConfigurationProperties("arthas")` 的 record 更稳。
4. **同前缀两个 `@ConfigurationProperties` 不冲突**：starter 用 `Map<String,Object>` 收配置喂给 agent，
   我们用 record 收同一份给 `/state` 展示，两个 bean 各自绑定互不影响。
5. **`HELP.md` 里的端口是错的**：写的是 `http://localhost:8081/actuator/arthas`，实际端口 8091（8081 归 `asura-admin-client`）。
6. **telnet 3658 / http 8563 默认只绑 127.0.0.1**。远程诊断不是"开放端口就行"，得配 tunnel server 或自己做端口转发。
7. **JDK 21+ 动态加载 agent 会打警告**：`WARNING: A Java agent has been loaded dynamically`，
   未来版本会默认禁止。真要常驻 agent，考虑 `-javaagent` 方式而不是运行时 attach。
8. **基本类型字段缺失会被填成 0，而 `@PositiveOrZero` 正好放行**。`QuoteLineRequest.unitPriceCents`
   原来是 `long`，请求里少给这个字段就直接算出一份"0 元报价"并 200 返回——错得毫无声响。
   改成 `Long` + `@NotNull` 才会变成 400 `lines[0].unitPriceCents`。凡是"0 是合法值"的数值字段都别用基本类型。
9. **`{"lines":[null]}` 会 500**。级联校验（`@Valid`）会跳过 `null` 元素，`null` 一路走到
   `OrderController.toOrderLine` 拆包时 NPE。元素上必须再标 `@NotNull`：`List<@NotNull @Valid QuoteLineRequest>`。
10. **金额乘法别裸乘**。`percentOff` 原来写的是 `cents * (100 - percent)`，金额接近 `Long` 上界时静默回绕，
   回绕出来的可能仍是正数，报出去的价就是错的。`plus`/`times` 早就用了 `Math.addExact`/`multiplyExact`，
   这里补上 `multiplyExact`/`addExact`：宁可抛 `ArithmeticException` 变 500，也不出错价。
11. **`19.99` 给整数字段会被静默截断**。Jackson 默认 `ACCEPT_FLOAT_AS_INT=true`，`Long`/`int` 字段收到小数时
   直接向零取整：`"unitPriceCents":19.99` → `19` 分（报出 0.19 元）、`"quantity":1.9` → `1` 件（少算一件的钱），
   最狠的是 `"unitPriceCents":-0.5` → `0`——正好绕过 `@PositiveOrZero`，200 返回一份 0 元报价。
   第 8 条把 `long` 换成 `Long` 只挡住了"缺字段"，挡不住"给小数"，因为截断发生在类型转换阶段、校验之前。
   修法是关掉这个特性（`spring.jackson.deserialization.accept-float-as-int: false`），让小数/指数形式
   （`1e3` 也算）一律 400。凡是"分"这类整数字段，都要在配置层关掉浮点截断，而不是在业务代码里补救。

## 7. 测试

```bash
# 单元测试 50 条，不启 Spring
mvn -pl asura-arthas -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 14 条，真起容器、真发 HTTP（RANDOM_PORT），不启任何 Testcontainers
mvn -pl asura-arthas -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **151/151 = 100%**、分支 **66/66 = 100%**、方法 45/45、类 15/15（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `domain/MoneyTest` | 5 | 加减乘无精度损失、负金额与负数量被拒、折扣向上取整到分、折扣区间 0~100、溢出抛错而不是出错价 |
| `domain/OrderLineTest` | 4 | 行金额、空白 sku、数量 0、单价为空 |
| `service/PricingServiceTest` | 7 | 三档折扣的 2/3/4/5 件边界、跨行累计件数、空行与 null、配了延迟仍算对、**配的 50ms 延迟真的等了：连调 6 次、总耗时 ≥ 250ms（单次 45ms 的断言在 2 核 runner 上会被冷启动开销盖住）** |
| `web/OrderControllerTest` | 4 | 入参逐字段转 `OrderLine`（分不换算）、多行保持顺序、响应同时给分与元、领域异常原样冒出 |
| `web/ApiExceptionHandlerTest` | 14 | 400 带原因与空白 message 回落、500 只回"服务内部错误"、字段错误平铺、状态码沿用传入值、框架 404/405/406/415 中文、路径斜杠两种入参、坏 JSON 有无字段路径两种 |
| `web/DiagnosticsControllerTest` | 6 | ping 固定 pong、uptime 走注入时钟（0/999/1000/1500/86400000 毫秒各一档，钉住"除以 1000"）、生产构造器落在真 JVM uptime 区间内、未配 tunnel 时返回 null、配了才回显、state 读配置 |
| `config/ArthasSettingsTest` | 2 | null/空串/纯空白都算未启用、有地址才算启用 |
| `web/dto/ResponseMappingTest` | 4 | `QuoteResponse` 六个字段各就各位、零元格式化成 `0.00`、请求与诊断记录 |
| `AsuraArthasApplicationTest` | 3 | 两个配置类都登记、构造器无副作用、`main` 委托 `SpringApplication.run` |

| 集成测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `QuoteApiIT` | 14 | 2 件无折扣、5 件 15%、数量 0 的字段错误体、空行 400、缺单价 400、`[null]` 400、404/405/415 中文、406 非空体、`19.99` / `-0.5` / `1.9` 一律 400、坏 JSON 中文、tunnel 默认关闭、ping |

单元测试覆盖的是**能算错的地方**：折扣三档的边界（2/3/4/5 件）、跨行累计件数而不是按行数、
`percentOff` 的向上取整（6997 × 85% = 5947.45 → 5948）、以及数量 0 / 空行 / 负金额这些拒绝路径。
补测时又加了一条容易漏的：**配了演示延迟也要算出同样的钱**——`LockSupport.parkNanos` 那段
只影响耗时，不影响金额；把等待写进计算路径就会算出错价。

`QuoteApiIT` 用 `webEnvironment = RANDOM_PORT` 起真容器，并在 `properties` 里排除 arthas 的两个自动配置类——
不排除的话，测试 JVM 也会 attach agent，既慢又没有断言价值（实测排除后日志里没有任何 `Arthas agent start success`）。

关键用例：

- `quotesFiveItemsWithFifteenPercent`：5 件必须命中 15% 档，小计 6997、应付 5948。
- `rejectsZeroQuantityWithFieldError`：断言 `application/problem+json` + 字段名 `lines[0].quantity`，
  证明 `@Valid` 标在集合元素上真的生效了。
- `exposesDiagnosticsStateWithoutTunnelServer`：`tunnelEnabled=false`、`tunnelServer` 为 null，
  钉住"默认不连外部地址"。
- `rejectsMissingUnitPriceInsteadOfQuotingZero` / `rejectsNullLine`：两条都是"校验漏了会静默出错或 500"的回归钉。
- `unknownPathAndWrongMethodDoNotBecome500`：这个模块有 `@ExceptionHandler(Exception.class)` 兜底，但
  `ResponseEntityExceptionHandler` 自带的 `NoResourceFoundException`/`HttpRequestMethodNotSupportedException`/
  `HttpMediaTypeNotSupportedException` 处理器更具体，解析时优先命中，所以 404/405/415 不会被兜成 500——
  实测过，加了断言免得以后有人把兜底挪进自定义 `@RestControllerAdvice` 时踩回去。
- `rejectsFloatingPointUnitPriceInsteadOfTruncating` / `rejectsNegativeFractionInsteadOfQuotingZero` /
  `rejectsFractionalQuantity`：三条都是"截断后仍能 200"的回归钉——`19.99` 变 0.19 元、`-0.5` 绕过
  `@PositiveOrZero` 变 0 元报价、`1.9` 件变 1 件。断言到字段名 `lines[0].unitPriceCents`，不只是状态码。
- `ApiExceptionHandlerTest.flattensFieldErrors`：用 `BeanPropertyBindingResult` + 手搓 `FieldError` + `MethodParameter`
  直接构造 `MethodArgumentNotValidException`，不启 Spring 也能验证"错误码平铺成顶层属性"。

## 8. 上生产前要补的

- **别把诊断端口放公网**。`3658` / `8563` 只在本机监听是默认的安全边界；要远程用，走受控网络里的 tunnel server，
  并且给 agent 设 `arthas.password`。
- **`/api/diagnostics/state` 要鉴权**。它暴露 agent-id 和端口，属于内部信息；示例为了能直接 curl 才放在主端口。
  生产可以挪到 `management.server.port` 或加 `@PreAuthorize`。
- **不要默认常驻 agent**。starter 会在启动时就 attach，生产镜像里更常见的是按需 `arthas-boot` 附加，
  用完 detach；常驻的话要评估内存和 `-javaagent` 的启动参数。
- **`management.endpoints.web.exposure.include` 收窄**：现在暴露 `health,arthas`，生产按需只留 `health`。
- **把结论变成信号**。`trace` 出来的耗时应该进指标（Micrometer timer）和告警，而不是每次出事都人工敲命令。
- **`latency-millis` 这类演示开关不能进生产配置**，本模块把它放在 `asura.arthas-demo` 前缀下，默认 0，
  但仍然建议在生产的 `application-prod.yml` 里显式覆盖掉。