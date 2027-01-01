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
`exposure.include: "*"`，控制台就能读到它的 bean 结构、配置项和线程栈；控制台一旦接受
任意 `healthUrl`，服务端就会替攻击者去请求内网与云元数据。README 第 8 节列了几处踩坑，
都是实测出来的。

## 2. 运行

两个 jar，先起监控端，再起被监控端：

```bash
mvn -B -pl asura-admin -am -DskipTests=true clean package

# 监控端，8158
java -jar asura-admin/target/asura-admin-1.6.11-SNAPSHOT.jar

# 被监控端，8159（另开一个终端）
java -jar asura-admin/target/asura-admin-1.6.11-SNAPSHOT-client.jar
```

浏览器打开 <http://localhost:8158>，用户名 `admin`、密码 `asura`（环境变量
`ADMIN_USER` / `ADMIN_PASSWORD` 可覆盖），几十秒内能看到 `asura-admin-client` 实例。

角色由启动类写死，不需要传 profile：`AsuraAdminServerApplication` 自己设 `server`，
`AsuraAdminClientApplication` 自己设 `client`。

## 3. 接口与端点

监控端（8158）：

| 路径 | 说明 |
| --- | --- |
| `/` | 控制台首页，需登录；响应里下发 `XSRF-TOKEN` cookie |
| `/instances` | 实例列表 JSON，需登录；带 `Accept: application/json` |
| `POST /instances` | 被监控端注册用，免 CSRF（调用方是机器）；地址受 SSRF 校验 |
| `POST/DELETE /instances/{id}/...` | 控制台上的写操作，必须带 `X-XSRF-TOKEN` |
| `/actuator/health` | 放行，供探活使用 |

被监控端（8159）：

| 路径 | 说明 |
| --- | --- |
| `/api/hello/{name}` | 示例业务接口，返回 `Greeting` record |
| `/actuator/**` | 全部要 HTTP Basic，账号取自 `spring.security.user.*` |
| `/actuator/health` | 完整详情（`show-details: always`） |
| `/actuator/info` | 应用信息，来自 `info.app.*` |
| `/actuator/metrics` | 指标列表 |
| `/actuator/loggers` | 日志级别，可在控制台上直接改 |

实测：

```
$ curl -s -o /dev/null -w "%{http_code}\n" -u admin:asura -D - http://localhost:8158/
HTTP/1.1 200
Set-Cookie: XSRF-TOKEN=c9c802fd-...; Path=/

$ curl -s -o /dev/null -w "%{http_code}\n" -X POST -H 'Content-Type: application/json' \
    -d '{"configuredLevel":"DEBUG"}' http://localhost:8159/actuator/loggers/org.asura
401                                    # 匿名改不动
$ curl -s -o /dev/null -w "%{http_code}\n" -u admin:asura http://localhost:8159/actuator/health
200

$ curl -s -u admin:asura -H "Accept: application/json" http://localhost:8158/instances
[{"id":"a97b4d0dad5b","registration":{"name":"asura-admin-client",...},
  "statusInfo":{"status":"UP"},
  "endpoints":[{"id":"loggers",...},{"id":"health",...},{"id":"metrics",...},{"id":"info",...}]}]
```

## 4. 类与约定

```
org.asura.admin.server
├── AsuraAdminServerApplication          监控端入口（@EnableAdminServer）
└── config/
    ├── AdminServerSecurityConfig        HTTP Basic + CSRF cookie + 放行静态资源与 POST /instances
    └── CsrfCookieFilter                 让每个响应都把 CSRF token 落到 cookie（见第 8 节）

org.asura.admin.client
├── AsuraAdminClientApplication          被监控端入口（不带 @EnableAdminServer）
├── config/ClientSecurityConfig          /actuator 与业务接口都要 HTTP Basic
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

**CSRF token 为什么必须写成 cookie。** SBA 的前端是 SPA，它用 axios 发写请求；
axios 默认从 `XSRF-TOKEN` cookie 读 token、放进 `X-XSRF-TOKEN` 头。而 Spring Security
默认的 `HttpSessionCsrfTokenRepository` 只把 token 放在 session 里，浏览器端一个 cookie
都拿不到，于是控制台上所有按钮 403（详见第 8 节）。这里改成
`CookieCsrfTokenRepository.withHttpOnlyFalse()`，并把 `CsrfTokenRequestAttributeHandler`
设成明文处理——默认的 BREACH 保护模式会对 token 做 XOR 编码，和 cookie 里的原值对不上，
校验必然失败。

**为什么 `POST /instances` 要跳过 CSRF。** 被监控端注册时调的是这个接口，它带的是
被监控端自己的凭据，不是控制台用户的会话。CSRF 校验会把它挡成 403，实例永远注册不上，
而日志里只看得到 SBA 的注册重试，看不出原因。

**被监控端为什么必须认证。** 早先它是整站 `permitAll` 的，理由是"示例应用没必要登录"。
实测的后果是：匿名 `POST /actuator/loggers/org.asura` 返回 **204**，日志级别真的被改成 DEBUG；
匿名 `GET /actuator/loggers` 返回 200 列出所有 logger；`show-details: always` 的 health 把
`diskSpace.path` 这类本机路径也吐给匿名访问者。注册到监控端并不会让它变安全——监控端
只是一个客户端，8159 这个端口本身是直接可达的。现在 `anyRequest().authenticated()` +
`httpBasic()`，账号来自 `spring.security.user.*`，监控端用
`spring.boot.admin.instance-auth.default-user-name/password` 带同一组凭据去探测。
CSRF 仍然 disable：调用方是机器，没有浏览器会话。

**为什么打开 SSRF 防护。** SBA 有 `spring.boot.admin.ssrf-protection.enabled`，默认是
**false**。这个开关关着的时候，任何拿到控制台账号的人都能 `POST /instances` 注册一个
`healthUrl` 指向 `169.254.169.254`（云元数据）或内网地址，SBA 的服务端会主动去请求它，
把响应当成健康检查结果。打开后 SBA 会校验 scheme 与解析出的 IP，loopback 和私网默认被拒，
要放行必须显式配 `allowed-cidrs`。

**被监控端为什么只开四个端点。** `health`、`info`、`metrics`、`loggers` 是控制台
真正会用到的；`beans`、`configprops`、`env`、`threaddump` 属于"能读就等于拿到内部结构"。
即便 `env` 的值在 Boot 4 里默认被掩码成 `******`，key 列表本身也已经够做侦察了。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `ADMIN_USER` / `ADMIN_PASSWORD` | `admin` / `asura` | 控制台登录账号；同时注入 `spring.security.user.*`（被监控端）与 `instance-auth.default-*`（监控端）；默认值是演示值，生产必须用环境变量覆盖 |
| `ADMIN_ALLOWED_CIDRS` | `127.0.0.0/8,::1/128` | SSRF 防护放行的地址段，仅本机演示够用；跨机部署要把被监控端所在网段加进来 |
| `ADMIN_SERVER_URL` | `http://localhost:8158` | 被监控端要注册到哪个监控端 |
| `CLIENT_SERVICE_URL` | `http://localhost:8159` | 被监控端上报给监控端的地址 |
| `server.port`（server） | 8158 | 监控端端口 |
| `server.port`（client） | 8159 | 被监控端端口 |
| `management.endpoints.web.exposure.include` | `health,info,metrics,loggers` | 被监控端暴露的端点 |
| `spring.boot.admin.ssrf-protection.*` | `enabled: true`、`allowed-schemes: http,https` | 注册地址校验，见第 5 节 |

`CLIENT_SERVICE_URL` 必须显式配。不配时 SBA client 上报的是它自己看到的网卡地址，
在容器或双网卡机器上经常是 `172.17.x.x` 或 `127.0.0.1`，监控端就连不上，
界面上表现为实例一直在 UP 与 OFFLINE 之间跳。

`spring.boot.admin.client.username/password` 只写在 `application-client.yml` 里。
写在顶层 `application.yml` 的话，监控端进程的上下文里也会有一份被监控端凭据，
哪天谁给监控端配了 `client.url`，监控端就会把自己注册到自己身上。

## 7. 测试

```bash
mvn -B -o -pl asura-admin -Dtest='!*IT' verify -Pcoverage   # 24 条单测 + 覆盖率
mvn -B -o -pl asura-admin -Dtest='*IT' test                  # 12 条集成
```

单测（MockMvc，不起真端口）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `AdminServerSecurityConfigTest` | 11 | 匿名读 `/instances` 401、带凭据 200、密码错 401、`/actuator/health` 匿名 200、静态资源放行、`POST /instances` 免 CSRF、**首页响应带 `XSRF-TOKEN` cookie**、**不带 token 的写操作 403**、**cookie + 头的写操作过**、`/instances/xxx` 不能绕过认证 |
| `ClientSecurityConfigTest` | 5 | 匿名读 `/actuator` 401、匿名写 401、带凭据读 metrics 200、业务接口两条、`/instances` 带凭据 404（被监控端不是监控端） |
| `AsuraAdminClientApplicationTest` | 3 | 没有 `@EnableAdminServer`、**不排除 `UserDetailsServiceAutoConfiguration`**（Basic 账号靠它装配）、`main` 固定加 `client` profile |
| `AsuraAdminServerApplicationTest` | 2 | `@EnableAdminServer` 存在、`main` 固定加 `server` profile |
| `DemoControllerTest` | 3 | 返回值、计数器名字与描述、`Greeting` 的值语义 |

集成（真端口，两个上下文同一 JVM）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `AdminServerSecurityIT` | 6 | 匿名读 `/instances` 401、匿名看不到控制台、密码错 401、**注册指向内网的实例被 SSRF 拦下**、带凭据读到空数组、**登出清掉 `XSRF-TOKEN` 且重新打开首页立刻拿到新 token** |
| `AdminClientRegistrationIT` | 6 | 真起监控端 + 被监控端：注册成功且 UP、上报端点只有白名单四项、被监控端自身没有 `/instances` 与首页、业务接口可访问、**被监控端 actuator 要凭据**、**控制台改日志级别走通（取 cookie token 再 POST）** |

覆盖率：行 49/49、分支 0/0（这个模块是直线代码，没有 if/else）、方法 19/19、类 7/7。

单测用 `MockMvc` 而不是再起一个 `RANDOM_PORT`：两条 filter chain 的差异（放行哪些路径、免不免 CSRF）
用 MockMvc 一条请求就能验，比起真容器快一个数量级；真端口的连通性由两个 IT 负责。

`AdminClientRegistrationIT.consoleCanChangeLogLevel` 是这组里最值钱的一条：它用
`java.net.http.HttpClient` 先 GET 首页拿 `Set-Cookie` 里的 `XSRF-TOKEN`，再带着
`Cookie` + `X-XSRF-TOKEN` 头 POST loggers，断言 204 并回读 DEBUG。这条链一旦断了，
控制台上所有按钮都点不动，而"能打开首页"这一条根本测不出来。

`AdminClientRegistrationIT.onlyWhitelistedEndpointsArePublished` 同样值钱：
`assertThat(ids).doesNotContain("beans", "env", "threaddump")`——把 `exposure.include` 改成 `*` 会立刻红。

## 8. 踩过的坑

**登出只清 session 不清理 `XSRF-TOKEN` cookie。** 浏览器留着已经失效的 token，
SPA 会把它放进 `X-XSRF-TOKEN`，拿到的是 403「拒绝访问」而不是 401「请重新登录」——
用户看到的是"点了没反应"。`logout.deleteCookies("XSRF-TOKEN")` 补上这一环，
并且要验证**登出后重新打开首页能立刻拿到新 token**，否则重新登录后每个写操作都 403。
注意 Tomcat 用 `Expires=Thu, 01 Jan 1970` 表达删除，不是 `Max-Age=0`，断言两种都要认。

**这个场景用 MockMvc 测不出来。** MockMvc 里 logout 之后的 `GET /` 响应不带 `Set-Cookie`
（会话模拟与真实容器不一致），单测会得到"没有 cookie"的假失败；换成真端口的
`AdminServerSecurityIT` 才能看到真实行为。凡是依赖 `Set-Cookie` 生命周期的断言，一律放 IT。

**只换 CSRF repository 不写 cookie。** Spring Security 6 起 token 是延迟加载的：
`CsrfFilter` 只把 `CsrfToken` 包成一个 supplier 放进请求属性，真正生成并 `saveToken`
（也就是写 cookie）必须有人调 `getToken()`。而 GET 请求不做 CSRF 校验，于是没人调——
浏览器打开控制台首页，一个 cookie 都没有。第一次跑 `csrfTokenIsPublishedInCookie` 报
`No cookie with name 'XSRF-TOKEN'` 就是这么来的。解法是加一个 `CsrfCookieFilter`，
挂在 `BasicAuthenticationFilter` 之后，对每个请求显式 `getToken()`。

**`setCsrfRequestAttributeName(null)` 会把模板搞坏。** 查资料时容易看到"把属性名设成 null
可以避免延迟加载"，但那样 `_csrf` 属性直接消失，Thymeleaf 模板里的 `${_csrf.headerName}`
渲染不出来，前端 `SBA.csrf.headerName` 是空的，axios 就不知道该往哪个头放 token。
这里保持默认的 `_csrf`，改用 eager filter。

**被监控端放行所有请求 ≠ 安全上无所谓。** 见第 5 节。这条坑最早写在这个 README 里是
"permitAll 是正确做法"，实测之后才发现匿名能改日志级别、能读到本机磁盘路径。
另外，为了消掉 "Using generated security password" 那句日志而排除
`UserDetailsServiceAutoConfiguration` 是个陷阱：那句日志本身是"有默认账号"的信号，
而在需要 Basic 认证的配置下，正是这条自动配置按 `spring.security.user.*` 装配账号。
排除它是把"顺便解决日志噪音"和"整站放行"绑在了一起。

**`localhost` 会解析成 `::1`。** 打开 SSRF 防护后只配 `allowed-cidrs: 127.0.0.0/8`，
本机注册会失败，日志是 `address '0:0:0:0:0:0:0:1' for host 'localhost' is not permitted`。
默认值里同时写了 `127.0.0.0/8` 和 `::1/128`。

**SSRF 拦截返回的是 500 不是 400。** SBA 的 `SsrfUrlValidator` 直接抛
`SsrfProtectionException`，没有映射成 4xx，所以控制台上注册一个非法地址看到的是
"Internal Server Error"。断言时用 `is5xxServerError()`，别断言具体码。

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