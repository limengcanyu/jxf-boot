# asura-skywalking

演示 SkyWalking Java Agent 的**接入方式**、**埋点 API 用法**，以及**没接上链路时怎么一眼看出来**。用户 CRUD 只是承载这些演示的壳，内存存储，没有数据库。

## 1. 这个模块解决什么问题

链路追踪的坑几乎都不在"写埋点代码"上，而在这些问题上：

- agent 到底挂上没挂上？挂了之后为什么 UI 上什么都看不到？
- 没有 agent 时，`@Trace` / `ActiveSpan` 这些 API 会不会把应用搞崩？
- 跨线程池的任务，traceId 怎么传过去？
- 一个请求出问题时，怎么让用户报出一个能在 UI 里搜到的 id？

模块给每个问题一个可验证的答案，其中最有价值的是 `/api/trace` 那个自检接口。

> **本机实测的结论**（Java 25 + Spring Boot 4.2 + agent 9.8.0）：agent 能加载，但**不会自动埋点 Spring MVC**。
> `/api/trace` 返回 `{"tracing":"NOT_INSTRUMENTED","traceId":"N/A"}`，
> agent 日志里 37 条 `is not activated`，原因是它的 Spring MVC 插件最高只到 `5.x`，
> 靠 `AnnotationBeanUtils`、`AbstractXsltView` 这些 witness class 判断是否激活，
> 而这些类在 Spring 6 就没了。详见 `HELP.md` 第 5 节。
>
> 所以这个模块**不能**声称"链路已经跑通"。它能证明的是：接入方式正确、API 用得对、
> 没接上时应用不受影响、以及"没接上"这件事本身是可见的。

整改前的情况：22 个类 942 行里没有一个测试（只有 `contextLoads`），
`/api/users?pageNum=999` 直接 500，业务异常返回 `HTTP 200 + {"code":404}`，
启动类自己挂着 `/hello` 和 `/health` 两个接口。

## 2. 运行

```bash
mvn -pl asura-skywalking -am -DskipTests=true clean package

# 不挂 agent（默认，埋点全部 no-op）
java -jar asura-skywalking/target/asura-skywalking-1.6.11-SNAPSHOT.jar

# 挂 agent
java -javaagent:/path/to/skywalking-agent/skywalking-agent.jar \
     -Dskywalking.agent.service_name=asura-skywalking \
     -Dskywalking.collector.backend_service=127.0.0.1:11800 \
     -jar asura-skywalking/target/asura-skywalking-1.6.11-SNAPSHOT.jar
```

端口 **8175**。原来写的是 8081，而本机 8081 被 Docker 占着（`com.docke` 监听 `127.0.0.1:8081`）——
Java 绑的是 `*:8081`，两者能同时 LISTEN：`curl localhost` 走 IPv6 打到 Java，
显式打 `127.0.0.1:8081` 打到 Docker。这种"能用但一半请求走错服务"比直接端口冲突更难查。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /api/trace` | **链路自检**：`tracing` 三态 + `traceId` + `spanId` |
| `GET /api/health` | 服务名、版本、链路状态 |
| `GET /api/users?pageNum=&pageSize=&username=&email=` | 分页查询，越界回空列表，参数非法 400 |
| `GET /api/users/{id}` | 详情，不存在 404 |
| `POST /api/users` | 创建，邮箱重复 400 |
| `PUT /api/users/{id}` | 局部更新 |
| `DELETE /api/users/{id}` | 删除 |
| `GET /api/users/async` | 三个线程池任务，用 Wrapper 携带链路上下文 |
| `GET /api/users/async/failure` | 异步任务抛异常，转成 500 并留 cause 日志 |
| `GET /actuator/health` | 真实健康状态（只暴露 health/info） |
| `GET /v3/api-docs` | OpenAPI 文档 |

每个响应都带 `X-Trace-Id` 头。

```bash
# 链路自检：三种状态之一
curl -s http://localhost:8175/api/trace
# {"code":0,"data":{"traceId":"N/A","spanId":-1,"tracing":"AGENT_MISSING"}}

# 响应头里也有
curl -s -D - -o /dev/null http://localhost:8175/api/health | grep -i x-trace-id
# X-Trace-Id: N/A

# 分页越界：200 + 空列表（整改前 500）
curl -s "http://localhost:8175/api/users?pageNum=999&pageSize=10"
# {"code":0,"data":{"data":[],"pageNum":999,"pageSize":10,"total":0,"pages":0}}

# 用户不存在：404，不是 HTTP 200（整改前是 200 + {"code":404}）
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8175/api/users/999
# 404
```

## 4. 类与约定

```
org.asura.skywalking
├── AsuraSkywalkingApplication   只做启动，不再挂 @RestController
├── config/AsyncConfig           ThreadPoolTaskExecutor，线程名 async-task-N
├── controller/
│   ├── MyUserController         /api/users（含 async、async/failure）
│   └── HealthController         /api/health、/api/trace
├── converter/UserConverter      实体 → 响应
├── dto/
│   ├── request/                 3 个 class（要绑定表单，不能是 record）
│   └── response/                3 个 record
├── entity/User                  原 vo/User
├── exception/                   BusinessException + GlobalExceptionHandler
├── service/                     MyUserService(+Impl)，埋点写在这一层
├── util/{PageSupport,TraceIds}  分页下标；traceId 三态读取的唯一出口
└── web/TraceIdResponseFilter    给每个响应加 X-Trace-Id
```

约定：

- **埋点只写在 service 层**，controller 不碰 `ActiveSpan`/`TraceContext`。
- **读 traceId 只走 `TraceIds`**，不要直接调 `TraceContext.traceId()`（原因见第 5 节）。
- **出参 record、入参 class**；实体叫 `entity`，不叫 `vo`。

## 5. 关键实现说明

**traceId 有三种"没拿到"，必须分开**

实测三种状态下 toolkit 的原始返回值：

| 状态 | `TraceContext.traceId()` | `spanId()` |
| --- | --- | --- |
| 没挂 agent | `""`（空串，不是 `null`） | -1 |
| agent 在，但没埋到点 | `"Ignored_Trace"` | -1 |
| 正常在链路里 | `"a1b2.3c4d.0.1"` | 0,1,2… |

直接拿原始值拼响应头有两个坑：空串会让客户端收到空 header；`Ignored_Trace` 看起来像个 traceId，
实际上在 UI 里搜不到任何东西，会让人把排查方向搞错（去查 collector 连没连上，而真正原因是插件没激活）。

`TraceIds.status()` 把三者映射成 `AGENT_MISSING` / `NOT_INSTRUMENTED` / `TRACED`，
`current()` 对前两者统一返回 `N/A`。

**`X-Trace-Id` 头**

`TraceIdResponseFilter` 是 `OncePerRequestFilter`，`HIGHEST_PRECEDENCE`，在业务逻辑之前就把头写好。
出问题时让用户报这个 id，运维直接去 UI 搜——这是链路追踪唯一有日常使用价值的产物。

**`@Trace` 与 `ActiveSpan` 的分工**

`@Trace(operationName = "...")` 管"这个方法在链路里叫啥"，UI 里不再是一串 lambda 名；
`ActiveSpan.tag(k, v)` 管"给当前 span 打业务标签"，可以按 tag 搜索；
`ActiveSpan.error(cause)` 让这个 span 标红并带上异常。

三者都是 no-op 安全的：没有 agent 时全部静默返回，不抛异常（`TraceIdsTest` 里钉住了这一条）。

**不要用 `Tracer.createLocalSpan`**

`Tracer` 系列方法在无 agent 时**返回 `null`**，紧接着 `span.tag(...)` 就是 NPE。
要手工埋点用 `ActiveSpan`，它没有返回值，天然安全。

**`allOf().join()` 抛的是 `CompletionException`**

整改前 `asyncGetUser` 的 catch 写的是 `InterruptedException | ExecutionException | TimeoutException`，
而 `join()` 抛的是 unchecked 的 `CompletionException`——任务一失败就穿透成 500，日志里一条自己的记录都没有。
另外原来的 catch 里对 `ExecutionException` 也执行 `Thread.currentThread().interrupt()`，
这会给一个正常结束的线程打上中断标记，后续 IO 会莫名抛 `ClosedByInterruptException`。
现在只对 `InterruptedException` 恢复中断标志。

还有一处漏网：`supplyAsync` 原来在 try 之外。线程池满时 `execute` 抛的 `RejectedExecutionException`
是同步冒出来的，`catch (CompletionException)` 接不住，最后由兜底 handler 变成「系统内部错误」——
同一个异步接口，任务内部失败说「异步任务执行失败」，线程池拒绝说「系统内部错误」。
现在三个 `supplyAsync` 都在 try 里，两类异常共用 `catch (CompletionException | RejectedExecutionException)`，
文案统一成 `异步任务执行失败: <原因>`（原因由 `reasonOf` 兜底，cause 没有 message 时用类名）。

**`pages` 的除零**

原来 `(int) Math.ceil((double) total / pageSize)`，`pageSize=0` 时 `total/0` 是 `Infinity`，
强转 int 得到 `2147483647`。实测 `?pageSize=0` 返回 `"pages":2147483647`。
现在由 `PageSupport.pageCount` 处理，size 非正回 0；同时 controller 上给 `pageSize` 加了 `@Min(1) @Max(100)`，
非法参数直接 400，不依赖下游兜底。

**启动类不是 controller**

原来 `AsuraSkywalkingApplication` 上有 `@RestController` + `@RequestMapping("/")`，
再配 `@GetMapping("/hello")`，拼出 `//hello`。实测这个请求落到静态资源处理器，抛
`NoResourceFoundException: No static resource hello for request '//hello'`，
再被兜底 handler 变成 500。现在接口在 `controller` 包，`//hello` 是 404。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8175` | 原来 8081，与本机 Docker 撞地址族 |
| `asura.skywalking.version` | `@project.version@` | `/api/health` 回显；package 时注入，当前为 `1.1.0` |
| `management.endpoints.web.exposure.include` | `health,info` | 不暴露 env/beans |
| `management.endpoint.health.show-details` | `never` | 不向匿名请求吐磁盘路径 |
| `logging.level.org.asura.skywalking` | `DEBUG` | 生产改 `INFO` |

agent 侧的配置不在这个文件里——它是 JVM 参数，见 `HELP.md`。

`logback.xml` 的改动：去掉 `scan="true"`（fat jar 里配置无法监视，每次启动刷两条 WARN）、
删掉硬编码 `/tmp/skywalking-logs` 的 file appender 和无人使用的 `fileLogger`。

## 7. 测试

```bash
# 纯单元（含 MockMvc，不启真实端口）：106 条
mvn -B -ntp -pl asura-skywalking -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
# 覆盖率：278/278 = 100%（分支 78/78，方法 79/79，类 17/17）
mvn -B -ntp -pl asura-skywalking -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage -o
# 集成（RANDOM_PORT 真容器）：9 条
mvn -B -ntp -pl asura-skywalking -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `controller/MyUserControllerTest` | 21 | CRUD、邮箱重复 400（含只差大小写）、用户名空白 400、字段校验、404、分页三种边界、415、`//hello` 404、异步成功与失败、`/api/trace` 三态、路径参数类型错 400、坏 JSON 400、405 |
| `controller/MyUserControllerUnitTest` | 5 | 控制器自己决定的状态码（创建 201）、分页参数组装成 `UserQueryRequest`、删除返回空 data |
| `controller/HealthControllerTest` | 3 | 服务名/版本来自注入值、`tracing` 与 `TraceIds.status()` 一致、未配置时回落 `unknown` |
| `service/impl/MyUserServiceImplTest` | 32 | 创建（id 自增、时间戳）、邮箱重复（含只差大小写三种）、查不到 404、更新四个分支、删除成功与 404、分页过滤与默认值、空白关键词不过滤、异步合并与失败链路、线程池拒绝两处、转换阶段抛 `CompletionException`、中断标志只在真被中断时置位、`reasonOf` 兜底、存量脏数据字段为 null、`ActiveSpan.error`/`tag` 五处链路留痕、更新刷新 `updatedAt` |
| `config/AsyncConfigTest` | 2 | 核心/最大/队列/存活/前缀/拒绝策略（`CallerRunsPolicy`）/关闭等待/`initialize` 逐个回读；线程工厂真的造两个线程，从 1 开始自增且是守护线程 |
| `exception/GlobalExceptionHandlerTest` | 13 | 十个 handler 各自的状态码 + body code + 文案、未知业务码降级 500、404 消息的单/双斜杠、空路径与 `resourcePath` 为 null |
| `exception/BusinessExceptionTest` | 4 | 四个工厂方法的状态码与消息拼装 |
| `util/TraceIdsStateTest` | 7 | `mockStatic(TraceContext)` 造出 `Ignored_Trace` / 真实 traceId / 空白串 / 占位符 `N/A` / `spanId` 抛异常；MDC 兜底与占位符过滤 |
| `util/TraceIdsTest` | 4 | 永不返回空或 `Ignored_Trace`、状态与值一致、无 agent 时 `AGENT_MISSING`、埋点 API 全 no-op 不抛异常 |
| `util/PageSupportTest` | 9 | 首页/末页/越界/页码 0 与负数/极大页码溢出/size 非正/总页数除零 |
| `converter/UserConverterTest` | 3 | null 入参返回 null、六个字段一一对应、空实体映射出全 null |
| `AsuraSkywalkingApplicationTest` | 3 | `@SpringBootApplication` 且没留控制器注解、构造器、`main` 传参 |
| `AsuraSkywalkingIT` | 9 | `/api/trace` 三态、每个响应带 `X-Trace-Id`、api-docs、404/405、分页边界、日期格式、actuator 收紧、无 agent 时异步照常 |

`TraceIdsTest` 是这一批里最值得抄的：它断言的是"**没有 agent 时**"的行为，
`statusIsAgentMissingWithoutAgent` 用 `Assumptions.assumeTrue` 跳过而不是失败——
所以同一套测试在挂了 agent 的 CI 里也能跑。

### 曾经"到不了"的三段，现在都到了

覆盖率从 83 条 / 96.64% 补到 97 条 / 100%（本轮补到 106 条），不是靠加 `assertThat(true)`，而是先承认那三段本来就是**真 bug 的形状**：

- `asyncGetUser` 的 `catch` 原来只接 `CompletionException`，而 `supplyAsync` 自己的
  `RejectedExecutionException` 在 try 之外、从 `execute` 同步抛出 → 线程池满时兜底 handler 给的是
  「系统内部错误」，同一个接口两种失败两种说法。**把三个 `supplyAsync` 挪进 try** 后两类异常共用一个出口。
- `asyncGetUserWithFailure` 里 `join()` 之后的 `return List.of()` 永远走不到：任务体硬编码抛异常。
  把任务体提成字段 `failingTask`，单测换成"不失败"的版本即可验证成功分支——顺带钉住"任务没失败时返回空列表"。
- 邮箱查重 `existsByEmail` 原来用 `email.equals(...)`：`Case@X.com` 与 `case@x.com` 各注册一次都成功。
  改成 `trim()` + `equalsIgnoreCase`，`email == null` 的不可达判断删掉（调用方已保证非空）。

`pageUsers` 的关键词判断从 `isEmpty` 改成 `isBlank`：`username=" "` 以前被当成"搜一个空格"，
返回恒空列表；现在当作没填。这三处都是"能跑但语义错"，不是覆盖率的数字游戏。

## 8. 踩过的坑

- **8081 端口被 Docker 占着**：`127.0.0.1:8081` 与 `*:8081` 能同时 LISTEN，请求打到哪个取决于地址族。
- **启动类挂 `@RequestMapping("/")`**：方法上的 `/hello` 变成 `//hello`，落到静态资源处理器。
- **agent 9.8.0 的 Spring MVC 插件只到 5.x**：Boot 4 上 `NOT_INSTRUMENTED`，不是配置能解决的。
- **`TraceContext.traceId()` 无 agent 时返回空串**：不是 `null`，`isEmpty` 判断和 `== null` 判断都会漏。
- **`Ignored_Trace` 不能当 traceId 用**：它只是说明"agent 在但没埋到点"，UI 里搜不到。
- **`Tracer.createLocalSpan()` 无 agent 时返回 `null`**：用 `ActiveSpan`。
- **`join()` 抛 `CompletionException`**：catch 老四样接不住。
- **`interrupt()` 打错对象**：只有 `InterruptedException` 该恢复中断标志。
- **`Math.ceil(total/pageSize)` 除零得 `Integer.MAX_VALUE`**：分页参数必须校验 + 兜底两层。
- **`logback.xml` 里 `scan="true"`**：fat jar 里必然刷 WARN。
- **`NoResourceFoundException` 不单独接住就是 500**：路径拼错被报成"系统内部错误"。
- **`getResourcePath()` 可能是 `null`**：`withLeadingSlash` 里先判 `null` 再判 `isEmpty`，否则处理 404 时再 NPE 成 500。
- **邮箱查重不能 `equals`**：`Case@X.com` 和 `case@x.com` 是同一个邮箱，大小写敏感等于允许同一个人注册两次。
- **更新 DTO 少了 `@NotBlank` 就是数据破坏**：创建拦住了 `"   "`，更新没拦，`PUT {"username":"   "}` 直接把用户名刷成空白。
  可省略字段要用 `@Pattern(regexp = "(?s).*\\S.*")`（null 放行）而不是 `@NotBlank`。
- **`@Size(min=2)` 管不住空白**：`"   "` 长度 3，长在空白上，长度校验一律放行。
- **`isEmpty` 判关键词会把空格当搜索词**：HTTP 参数 `username=%20` 很常见，一律用 `isBlank`。
- **`supplyAsync` 在 try 之外**：`RejectedExecutionException` 从 `execute` 同步抛出，`catch (CompletionException)` 接不住。