# asura-admin

Spring Boot Admin 的监控端与被监控端，一个模块打两个 jar。

## 1. 这个模块解决什么问题

Spring Boot Admin（SBA）是一个独立的可视化控制台：它把各个 Spring Boot 应用的 `/actuator`
聚合到一个网页上，能看到实例列表、健康状态、指标曲线、日志级别调整、环境变量。
它由两半组成——**监控端**（server，跑 SBA 自己）和**被监控端**（client，主动注册上去）。
两边的依赖完全不同，但概念上是同一件事的两面，所以放在一个模块里，用两个 main class、
两个 Maven 分类器打两个 jar。

这个模块同时也是仓库里最容易"抄错"的一段代码，因为它演示的东西天然危险：
控制台一旦没有鉴权，被监控应用的内部状态就是公开的；被监控端一旦
`exposure.include: "*"`，控制台就能读到它的 bean 结构、配置项和线程栈。
README 第 8 节列了几处踩坑，都是实测出来的。

## 2. 运行

两个 jar，先起监控端，再起被监控端：

```bash
mvn -B -pl asura-admin -am -DskipTests=true clean package

# 监控端，8158
java -jar asura-admin/target/asura-admin-1.3.0-SNAPSHOT.jar

# 被监控端，8159（另开一个终端）
java -jar asura-admin/target/asura-admin-1.3.0-SNAPSHOT-client.jar
```

浏览器打开 <http://localhost:8158>，用户名 `admin`、密码 `asura`（环境变量
`ADMIN_USER` / `ADMIN_PASSWORD` 可覆盖），几十秒内能看到 `asura-admin-client` 实例。

角色由启动类写死，不需要传 profile：`AsuraAdminServerApplication` 自己设 `server`，
`AsuraAdminClientApplication` 自己设 `client`。

## 3. 接口与端点

监控端（8158）：

| 路径 | 说明 |
| --- | --- |
| `/` | 控制台首页，需登录 |
| `/instances` | 实例列表 JSON，需登录；带 `Accept: application/json` |
| `/actuator/health` | 放行，供探活使用 |

被监控端（8159）：

| 路径 | 说明 |
| --- | --- |
| `/api/hello/{name}` | 示例业务接口，返回 `Greeting` record |
| `/actuator/health` | 完整详情（`show-details: always`） |
| `/actuator/info` | 应用信息，来自 `info.app.*` |
| `/actuator/metrics` | 指标列表 |
| `/actuator/loggers` | 日志级别，可在控制台上直接改 |

实测：

```
$ curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8158/
401
$ curl -s -u admin:asura -H "Accept: application/json" http://localhost:8158/instances
[{"registration":{"name":"asura-admin-client",...},"statusInfo":{"status":"UP"},
  "endpoints":[{"id":"loggers",...},{"id":"health",...},{"id":"metrics",...},{"id":"info",...}]}]
$ curl -s http://localhost:8159/api/hello/rock
{"name":"rock","message":"hello from asura-admin client","at":"2026-12-10T17:51:08.702016+08:00"}
$ curl -s http://localhost:8159/actuator/metrics/asura.admin.client.hello
{"name":"asura.admin.client.hello","measurements":[{"statistic":"COUNT","value":2.0}]}
```

## 4. 类与约定

```
org.asura.admin.server
├── AsuraAdminServerApplication          监控端入口（@EnableAdminServer）
└── config/AdminServerSecurityConfig     HTTP Basic + 放行静态资源与 POST /instances

org.asura.admin.client
├── AsuraAdminClientApplication          被监控端入口（不带 @EnableAdminServer）
├── config/ClientSecurityConfig          放行所有请求（见第 8 节第一条坑）
└── controller/DemoController            示例业务接口 + 计数器指标
```

两个启动包互不扫描：server 只扫 `org.asura.admin.server.**`，client 只扫
`org.asura.admin.client.**`，所以各自的 `config` 不会串到对方身上。

## 5. 关键实现说明

**两个 jar 怎么打出来。** 父 POM 给所有模块挂了 `spring-boot-maven-plugin` 的 repackage，
本模块额外加一个带 `classifier=client` 的 execution，并把 `mainClass` 指到 client 的入口。
`java -jar` 只能跑一个 main class，这是唯一能让两个角色各自独立启动、又只维护一份 pom 的办法。

**为什么监控端要鉴权。** SBA 会把被监控应用的 `/actuator` 全部代理出来。不鉴权时，
任何能访问 8158 的人都能打开被监控端的 beans、env、threaddump——这不是"示例环境无所谓"，
而是这份代码被复制走之后的第一批事故来源。

**为什么 `POST /instances` 要跳过 CSRF。** 被监控端注册时调的是这个接口，它带的是
被监控端自己的凭据，不是控制台用户的会话。CSRF 校验会把它挡成 403，实例永远注册不上，
而日志里只看得到 SBA 的注册重试，看不出原因。

**被监控端为什么只开四个端点。** `health`、`info`、`metrics`、`loggers` 是控制台
真正会用到的；`beans`、`configprops`、`env`、`threaddump` 属于"能读就等于拿到内部结构"。
即便 `env` 的值在 Boot 4 里默认被掩码成 `******`，key 列表本身也已经够做侦察了。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `ADMIN_USER` / `ADMIN_PASSWORD` | `admin` / `asura` | 控制台登录账号，同时也是被监控端注册用的凭据；默认值是演示值，生产必须用环境变量覆盖 |
| `ADMIN_SERVER_URL` | `http://localhost:8158` | 被监控端要注册到哪个监控端 |
| `CLIENT_SERVICE_URL` | `http://localhost:8159` | 被监控端上报给监控端的地址 |
| `server.port`（server） | 8158 | 监控端端口 |
| `server.port`（client） | 8159 | 被监控端端口 |
| `management.endpoints.web.exposure.include` | `health,info,metrics,loggers` | 被监控端暴露的端点 |

`CLIENT_SERVICE_URL` 必须显式配。不配时 SBA client 上报的是它自己看到的网卡地址，
在容器或双网卡机器上经常是 `172.17.x.x` 或 `127.0.0.1`，监控端就连不上，
界面上表现为实例一直在 UP 与 OFFLINE 之间跳。

## 7. 测试

```bash
mvn -B -pl asura-admin -am test                  # 20 条单测
mvn -B -pl asura-admin -am verify -Pintegration  # + 8 条集成
```

单测（MockMvc，不起真端口）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `AdminServerSecurityConfigTest` | 8 | 匿名读 `/instances` 401、带凭据 200、密码错 401、`/actuator/health` 匿名 200、静态资源放行（不是 401/403）、`POST /instances` 不带 CSRF token 不被 403、带 token 也能过、`/instances/xxx` 不能绕过认证 |
| `ClientSecurityConfigTest` | 4 | 匿名访问 `/api/**` 与 `/actuator/metrics` 都是 200、无 token 的 POST 不是 403（CSRF 已关）、`/instances` 是 404（被监控端不是监控端） |
| `AsuraAdminClientApplicationTest` | 3 | 没有 `@EnableAdminServer`、排除 `UserDetailsServiceAutoConfiguration`、`main` 固定加 `client` profile |
| `AsuraAdminServerApplicationTest` | 2 | `@EnableAdminServer` 存在、`main` 固定加 `server` profile |
| `DemoControllerTest` | 3 | 返回值、计数器名字与描述、`Greeting` 的值语义 |

集成（真端口，两个上下文同一 JVM）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `AdminServerSecurityIT` | 4 | 匿名读 `/instances` 401、匿名看不到控制台、密码错 401、带凭据读到空数组 |
| `AdminClientRegistrationIT` | 4 | 真起监控端 + 被监控端：注册成功且 UP、上报端点只有白名单四项、被监控端自身没有 `/instances` 与首页、业务接口可访问 |

单测用 `MockMvc` 而不是再起一个 `RANDOM_PORT`：两条 filter chain 的差异（放行哪些路径、免不免 CSRF）
用 MockMvc 一条请求就能验，比起真容器快一个数量级；真端口的连通性由两个 IT 负责。

`AdminClientRegistrationIT.onlyWhitelistedEndpointsArePublished` 是这组里最值钱的一条：
`assertThat(ids).doesNotContain("beans", "env", "threaddump")`——把 `exposure.include` 改成 `*` 会立刻红。

## 8. 踩过的坑

**`exclude = SecurityAutoConfiguration` 挡不住默认登录页。** 被监控端和监控端共享同一个
pom，`spring-boot-starter-security` 在 classpath 上，被监控端会被套一层表单登录。
先试的是在主类上排除 `SecurityAutoConfiguration`，不行：`UserDetailsServiceAutoConfiguration`
照样生成一个随机密码并装上默认 filter chain，日志里照旧打印
"Using generated security password"。最终解法是给它一条 `@Order(HIGHEST_PRECEDENCE)`
的 `permitAll` 链（`ClientSecurityConfig`），再单独排除 `UserDetailsServiceAutoConfiguration`
把那句误导人的日志去掉。

这个坑的症状很隐蔽：注册成功、状态 UP，但控制台上只有一个 `health` 端点。
因为 `/actuator` 索引是 401，SBA 探测不到其余端点，其余页签全是空的。

**用 profile 切角色，切出来的是两个监控端。** 早期版本只有一个启动类，靠
`--spring.profiles.active=client` 起"被监控端"，而 `@EnableAdminServer` 在类上。
结果 8159 端口上是一个完整的 SBA：首页能打开、`/instances` 返回 200。
只有真去看一眼 8159 才会发现——注册流程本身完全正常。

**`SpringApplicationBuilder.properties()` 是最低优先级的。** 测试里用它设 `server.port`
会被 `application-client.yml` 里的 `server.port: 8159` 盖掉，测试就去连一个没人监听的端口，
报的是 `Connection refused`，很容易被误判成"服务没起来"。端口这类必须赢的配置要用命令行参数
`--server.port=...`。

**不带 `Accept: application/json` 时 `/instances` 返回的是 HTML。** `/instances` 同时是
控制台的前端路由，`curl` 默认的 Accept 会拿到 SPA 的 `index.html`。写断言时忘了加这个头，
症状是 `JsonParse Unexpected character ('<' (code 60))`。

**匿名访问 `/` 是 302 不是 401。** 配了 `formLogin` 之后，浏览器类请求会被重定向到登录页，
测试客户端跟着重定向走一圈拿到 200 的登录页 HTML，看起来"匿名也能访问"。
要断言 401 就得让请求明确是 JSON（`Accept: application/json`），或者直接断言响应里
不含 `<title>Spring Boot Admin</title>`。