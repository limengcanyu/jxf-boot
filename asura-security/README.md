# asura-security

JWT + RBAC 的完整落地示例：登录拿令牌、带令牌访问、角色控制到"这一行数据能不能看"。

- 端口：**8104**
- 演示页：`http://localhost:8104/`（登录后可点各个接口，直接看到 200 / 401 / 403 的差别）
- 演示账号：`alice / password123`（ROLE_USER）、`admin / password123`（ROLE_ADMIN）、
  `bob / password123`（已禁用，用来验证 403）

## 1. 目录结构

```
org.asura.security
├── AsuraSecurityApplication
├── config/
│   ├── SecurityProperties      app.security.jwt.* / cors.*，@Validated 启动期校验
│   ├── SecurityConfig          filter chain、@EnableMethodSecurity、CORS、PasswordEncoder
│   └── MybatisPlusConfig       @MapperScan（写错包名会导致上下文起不来）
├── persist/
│   ├── UserAccount             持久化对象，**不实现 UserDetails**
│   └── UserAccountMapper       按用户名查、查角色名、授角色、启停
├── security/
│   ├── UserPrincipal           登录期主体（含密码哈希，toString 已遮蔽）
│   ├── AuthenticatedUser       令牌期主体（不含任何密码材料）
│   ├── JwtTokenService         签发/解析，HS512 + issuer 校验 + 时钟偏移
│   ├── JwtAuthenticationFilter Bearer 令牌 → SecurityContext
│   ├── AuthFailure             区分"过期"与"无效"
│   ├── AccountAccess           "是不是本人"的唯一口径（忽略大小写，@PreAuthorize 也用它）
│   └── SecurityProblemWriter   过滤器链上的 401/403（problem+json）
├── service/
│   ├── AccountService          注册（建账号 + 授默认角色，同一事务）、查询、启停
│   ├── AccountDetailsService   登录期加载账号与角色
│   ├── AccountSnapshot         详情视图模型
│   ├── AccountSummary          列表视图模型（不带角色，避免 N+1）
│   └── exception/              DuplicateUsernameException、AccountNotFoundException
└── web/
    ├── AuthController          /api/auth/login、/register、/me
    ├── UserController          /api/users/{username}（@PreAuthorize 行级）、/api/users（仅 ADMIN）
    ├── AdminController         /api/admin/**（URL 级规则保护）
    ├── dto/                    Login/Register/SetEnabled 请求，Token/User/Me 视图
    └── exception/              ApiExceptionHandler（RFC 9457，无 Exception 兜底）
```

## 2. 启动

需要一个真实 MySQL（本机 Docker 一行起一个）：

```bash
docker run -d --name asura-mysql -p 3306:3306 \
  -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4

mvn -pl asura-security -am spring-boot:run
```

默认连 `jdbc:mysql://127.0.0.1:3306/asura_security`（`createDatabaseIfNotExist=true`，
库不存在自动建），账号 `root` / `PassW0rd321`，可用 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 覆盖。
`db/schema.sql` 建三张表（InnoDB + utf8mb4），`db/data.sql` 用 `INSERT ... SELECT ... WHERE NOT EXISTS`
灌种子账号——两个脚本都幂等，重启、反复启动都不会撞主键，也不会把已注册的账号冲掉。

## 3. 接口

### 登录

```bash
curl -s -X POST localhost:8104/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"password123"}'
```

```json
{
  "accessToken": "eyJhbGciOiJIUzUxMiJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-08T12:38:05.656791Z",
  "username": "alice",
  "roles": ["ROLE_USER"]
}
```

`expiresAt` 一定要返回：前端能在过期之前换取新令牌，而不是等某个请求突然 401 再猜。

### 注册

```bash
curl -s -X POST localhost:8104/api/auth/register -H 'Content-Type: application/json' \
  -d '{"username":"newcomer","password":"password123","email":"n@example.com","fullName":"New"}'
```

`201` + `{"username":"newcomer","email":"n@example.com","fullName":"New","enabled":true,"roles":["ROLE_USER"]}`

### 带令牌访问

```bash
TOKEN=...   # 上面的 accessToken
curl -s -H "Authorization: Bearer $TOKEN" localhost:8104/api/auth/me
curl -s -H "Authorization: Bearer $TOKEN" localhost:8104/api/users/alice    # 200
curl -s -H "Authorization: Bearer $TOKEN" localhost:8104/api/users/admin    # 403
curl -s -H "Authorization: Bearer $TOKEN" localhost:8104/api/users          # 403（仅 ADMIN）
```

### 管理端

```bash
ADMIN=$(curl -s -X POST localhost:8104/api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"password123"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')

curl -s -H "Authorization: Bearer $ADMIN" localhost:8104/api/users
curl -s -X PUT localhost:8104/api/admin/users/bob/enabled \
  -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' -d '{"enabled":false}'
```

### 错误响应

所有错误都是 `application/problem+json`：

| 场景 | 状态码 | `title` |
| :--- | :--- | :--- |
| 没带令牌 | 401 | 未认证（响应头 `WWW-Authenticate: Bearer`） |
| 令牌过期 | 401 | 凭据已过期 |
| 令牌被篡改 / 签发方不符 | 401 | 凭据无效（`WWW-Authenticate: Bearer error="invalid_token"`） |
| 密码错 / 用户不存在 | 401 | 登录失败（两者文案完全相同） |
| 账号被禁用 | 403 | 账号不可用 |
| 角色不够 | 403 | 权限不足 |
| 用户名重复 | 409 | 用户名已存在 |
| 字段校验失败 | 400 | 参数校验失败（带 `errors` 数组） |
| 已认证但路径不存在 | 404 | 资源不存在（`资源不存在：/api/nope`） |
| 请求方法不支持 | 405 | 请求方法不支持（附该路径支持的方法） |
| `Content-Type` 不支持 | 415 | 请求内容类型不支持（附只接受哪些类型） |
| `Accept` 不匹配 | 406 | 无法按 Accept 返回（附只产出哪些类型） |
| 路径变量类型错（如 `/{id}` 传 `abc`） | 400 | 参数类型错误 |

框架自己抛的 4xx 由 `handleExceptionInternal` 统一成中文（与过滤器链上的 401/403、业务异常同一个信封）。
未认证时 `/api/**` 会先被 401 拦下，所以 404/405/415 这几行要带令牌才看得到。

## 4. 容易踩的坑

1. **`@EnableMethodSecurity` 少了，`@PreAuthorize` 会被静默忽略**。改造前这个模块就是这样：
   `@PreAuthorize("hasRole('ADMIN')")` 写在控制器上，普通用户照样 200。没有警告、没有日志，
   只有"为什么谁都能进管理员接口"这一个问题。加完它，`/api/users/{username}` 才会真的拦人。
2. **没写 `-parameters` 编译，`#username` 全部为 null**。方法级 SpEL 靠参数名取值，
   注解处理器把参数名擦掉之后表达式恒为 false——表现是"本人看自己的资料也 403"。
   本仓库在根 pom 里统一开了 `-parameters`。
3. **`authentication.name` 的取值顺序是 UserDetails → AuthenticatedPrincipal → Principal → `toString()`**。
   令牌认证的 principal 如果是个普通 record（前三种都不沾），`name` 会变成整段 toString，
   于是 `#username == authentication.name` 永远不成立。**实现 `AuthenticatedPrincipal` 并返回用户名**。
4. **认证成功后的 authorities 不只包含角色**。Spring Security 7 会追加
   `FACTOR_PASSWORD`（`FactorGrantedAuthority`），表示"本会话用了密码因子"。
   直接把它塞进 JWT 的 `roles` 声明，前端拿到的角色列表就多一项 `FACTOR_PASSWORD`。
   按 `ROLE_` 前缀过滤，或改用 `hasAuthority` 语义。
5. **只查用户不查角色，就得到"登录成功但处处 403"**。`loadUserByUsername` 必须把角色一起带上；
   权限集为空时日志里什么都没有，只有一句 403。
6. **过滤器类不要标 `@Component`**。`Filter` 的 bean 会被 Boot 自动注册到 servlet 容器，
   与 `addFilterBefore` 里的那一个重复存在，执行顺序也不再由 security 链决定。
   直接在配置里 `new` 一个实例、只挂进链。
7. **未认证默认回 403 而不是 401**。不开 formLogin/httpBasic 时，Spring Security 用
   `Http403ForbiddenEntryPoint`，于是"没登录"和"权限不够"对客户端是同一个状态码。
   配 `exceptionHandling().authenticationEntryPoint(...)`，并带上 RFC 6750 要求的 `WWW-Authenticate`。
8. **定义了 `CorsConfigurationSource` bean 不等于 CORS 生效**。必须 `http.cors(...)` 把它接进链；
   否则响应里一个 `Access-Control-*` 头都没有，跨域前端全程被浏览器拦。
   本次改造前就是这个状态：bean 写了 20 行，一条都没起作用。
9. **`allowCredentials(true)` 与 `allowedOrigins("*")` 不能共存**——浏览器直接拒绝。
   列具体来源；`allowedOriginPatterns("*")` 虽然能跑，但等于任何站点都能带着凭证打你的接口。
   更坑的是它**不在启动期报错**：应用照常 `Started`，然后每个带 `Origin` 的请求都抛
   `IllegalArgumentException`，客户端只看到 500。`SecurityProperties.Cors` 现在会在绑定时
   直接拒绝 `"*"`，把 500 提前成启动失败。
10. **BCrypt 只使用密码前 72 字节**，超出部分静默丢弃。UTF-8 一个汉字 3 字节，
    100 个汉字的"强密码"实际只有前 24 个字生效。所以 `@Size(max = 64)` 是安全上限，不是随意限制。
11. **登录失败不能区分"用户不存在"和"密码错"**。`DaoAuthenticationProvider` 默认把
    `UsernameNotFoundException` 折叠成 `BadCredentialsException`，别自己把它解包回 404。
12. **校验注解光写不生效**。改造前的注册接口 `@Valid` 加在实体上，实体一个约束注解都没有，
    于是空用户名、空密码都能注册成功——数据里躺着一个 `username=''` 的账号。
    请求体用专门的 record（`RegisterRequest`），而不是复用实体。
13. **`spring.sql.init.mode=always` 只有在脚本幂等时才安全**。内存库换进程就干净，真实库不会：
    第二次启动如果脚本还是裸 `INSERT`，直接撞唯一键、种子账号登不上；反过来脚本用
    `INSERT ... SELECT ... WHERE NOT EXISTS`，重复执行就只是"什么都不做"。所以本模块的
    `db/schema.sql`（`CREATE TABLE IF NOT EXISTS`）和 `db/data.sql` 都按幂等写，
    本地库被反复启动、被多个测试上下文共用都不会出事。
14. **`@ExceptionHandler(Exception.class)` 兜底会把 404 变 500**，还会把内部异常消息原文回给客户端
    （改造前打到 `/api/nope` 返回 `{"message":"No static resource api/nope for request '/api/nope'."}`）。
    只翻译自己的业务异常，框架异常交给 `ResponseEntityExceptionHandler`。
15. **生产不能靠应用启动去建表**。`application-prod.yml` 里 `spring.sql.init.mode=never`，
    结构变更走 Flyway/Liquibase；否则一次重启就有机会改 schema，回滚时无从对照。
16. **`exp` 与 `sub` 都是可选声明，不校验就会把坏令牌当成别的东西**。JJWT 只校验"有则合法"：
    缺 `exp` 时 `claims.getExpiration().toInstant()` 直接 NPE，而过滤器只 catch `JwtException`，
    NPE 穿透成 **500**；缺 `sub` 时认证仍能建成（`AuthenticatedUser(null, [])`），
    随后每个授权判断都失败，客户端拿到 **403「权限不足」**——看起来像越权，不像坏令牌。
    真实端口都复现过。`JwtTokenService.parse` 现在显式要求两者存在，缺一个就抛
    `MalformedJwtException`，统一落到 401「凭据无效」。
17. **"是不是本人"必须忽略大小写，否则自锁保护可以被一句大小写绕过**。`users.username` 在 MySQL 里
    是大小写不敏感的（默认 `utf8mb4_0900_ai_ci`），`WHERE username = ?` 用 `ADMIN` 命中 `admin` 那条记录；
    而 Java 的 `String.equals` 区分大小写。两处直接写 `equals` 的后果都实测过：
    `GET /api/users/Alice` 拿 alice 自己的令牌返回 **403**（看自己被拒）；
    `PUT /api/admin/users/ADMIN/enabled {"enabled":false}` 返回 **200**（管理员把自己禁掉，
    而正常写法的同一请求是 409）。后者意味着最后一个 ADMIN 可以被自己一句话禁掉，整套管理端锁死。
    现在两个入口都走 `AccountAccess.isSelf`（`equalsIgnoreCase`，null 一律不相等），
    SpEL 里写成 `@accountAccess.isSelf(#username, authentication.name) or hasRole('ADMIN')`。
    这类 bug 只在**真实 MySQL** 上出现——内存库若默认大小写敏感，两个用例都"通过"。
18. **`Duration` 类型的配置项，裸数字按毫秒解析**。`app.security.jwt.ttl: 15` 不是 15 分钟，
    是 15 **毫秒**；令牌签发成功、`clockSkew` 再把它兜到 30 秒，之后所有请求 401。
    配置文件里那一行看起来完全正常，日志里一句警告也没有。`SecurityProperties.Jwt` 现在要求
    `ttl >= 1s`、`clock-skew` 在 0~5 分钟之间，启动即拦；写配置时始终带单位（`15m`、`30s`）。

19. **BCrypt 的边界是 72 字节，不是 72 字符；而 Spring Security 7 不再静默截断。**
    `@Size(max = 64)` 计的是字符数——64 个汉字是 64 字符（校验通过）、192 字节（远超 BCrypt 上限）。
    老版本 BCrypt 实现会把超出的部分悄悄丢掉，现在 `BCryptPasswordEncoder.encode` 直接抛
    `IllegalArgumentException: password cannot be more than 72 bytes`。两者叠加的结果是：
    **一个完全合法的注册请求（64 个汉字密码）在 service 里炸成 500**，客户端拿到的是服务端故障。
    `LoginRequest` 侧稍好一点：`matches` 对超长输入返回 `false`（401），但也白白跑了一次 BCrypt。
    现在 `RegisterRequest.isPasswordWithinBcryptByteLimit()` 按 UTF-8 字节数在入口拦住（回 400），
    `LoginRequest` 补 72 字符上限省掉那次无意义的哈希。**只要用 BCrypt，密码必须同时有字符上限和字节上限。**

## 5. 鉴权是怎么走的

```
POST /api/auth/login
  AuthController → AuthenticationManager → DaoAuthenticationProvider
      → AccountDetailsService.loadUserByUsername  (查用户 + 查角色)
      → BCrypt 比对
  → 签发 JWT {iss, sub, jti, iat, exp, roles}
  ← 200 {accessToken, expiresAt, roles}

GET /api/users/alice   Authorization: Bearer <token>
  JwtAuthenticationFilter → 验签 + exp + iss → AuthenticatedUser(sub, roles) → SecurityContext
  → AuthorizationFilter（URL 规则：/api/** 需认证）
  → @PreAuthorize("#username == authentication.name or hasRole('ADMIN')")
      false → AccessDeniedException → ExceptionTranslationFilter → 403 problem+json
  没有 Authorization 头 → AuthenticationEntryPoint → 401 + WWW-Authenticate
```

两层规则的划分是刻意的：**URL 级管"这个路径谁能进"（`/api/admin/**`），方法级管"这条数据谁能看"**
（`#username == authentication.name`）。URL 规则表达不了后者，只能写死在方法上。

## 6. 测试

```bash
# 单元测试 113 条，不启 Spring、不连数据库，行覆盖 333/333 = 100%，分支 94/94 = 100%
mvn -B -ntp -pl asura-security -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 27 条，Testcontainers 起 mysql:8.4，随机端口 + JDK HttpClient 走完整过滤器链
mvn -B -ntp -pl asura-security -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 跑完必须清掉测试容器（只清 testcontainers 标签，别动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

- `SecurityFilterChainAssemblyTest`（4 条）：直接 `new HttpSecurity` 把链 build 出来，断言能构建、
  JWT 过滤器在 `AuthorizationFilter` 之前、表单登录/Basic/登出确实被关掉、CORS 只挂 `/api/**`
  且带凭证时不用通配符。这段代码编译期不会报错，只有真 build 一次才知道写法在 Spring Security 7 里还成立。
- `AuthIT` / `AuthorizationIT` / `SecurityFilterChainContextIT` / `SecurityErrorResponseIT`
  都 `extends AbstractMySQLIntegrationTest`：容器是 JVM 级单例，四个类共用同一个库，
  种子数据靠 `data.sql` 的幂等写法保证"跑几遍都一样"。

- `JwtTokenServiceTest`（9 条）：签发-解析往返、过期被拒、换密钥被拒、异地签发方被拒、载荷被篡改被拒，
  外加缺 `exp` / 缺 `sub` / 空串 `sub` / 空白 `sub` 四条必须抛 `MalformedJwtException`。
  "过期"现在用手签的过期令牌：`ttl` 有了启动期校验（负数、毫秒级一律拒绝），
  不能再拿负 TTL 造过期令牌了；手签还比 `Thread.sleep` 赌时间可靠。
- `SecurityPropertiesTest`（12 条）：默认值（clockSkew 30s、CORS 回落 localhost:5173）、
  短密钥校验，以及本轮新增的 `ttl` 下限（15ms/0/负数全拒、1s 起步放行）、
  `clock-skew` 范围（负与 >5 分钟拒）、CORS `"*"` 拒绝（含混在列表里的 `" * "` 与 `null` 元素）。
- `AccountAccessTest`（4 条）：「是不是本人」的唯一口径——大小写、不同人、任一方为 null。
  这几条钉的是两个真实故障：看自己 403、管理员绕过自锁把自己禁掉。
- `ApiExceptionHandlerTest`（6→18 条）：业务异常映射之外，补框架 4xx 的中文文案
  （路径/方法/内容类型/Accept/参数类型/缺参 + 通用兜底）。
- `RegisterRequestValidationTest`（9 条）：直接跑 Bean Validation，覆盖空用户名、非法字符、
  短密码、坏邮箱，以及**密码的 72 字节边界**——24 个汉字（72 字节）放行、25 个汉字（75 字节）拒、
  64 个汉字（192 字节，字符数合法）拒、null 只报 `@NotBlank` 不报字节。
  这四条钉的是一个真 500：`@Size(max = 64)` 计的是字符，而 Spring Security 7 的 BCrypt
  对超过 72 **字节**的密码直接抛 `IllegalArgumentException`，见第 4 节第 19 条。
- `AccountServiceTest`（11 条）：注册/改密/启停与错误翻译。其中 `setEnabledSameStateIsNotMissing` 断言
  "UPDATE 影响 0 行但账号存在" 仍然成功，`concurrentDuplicateInsertIsMappedToConflict` 断言唯一键冲突
  被翻成 409——两条都是被真实故障逼出来的回归用例，见第 8 节。
- `AuthIT`（9 条，真库 + 随机端口）：登录返令牌与角色、密码错 401、未知用户与密码错**文案完全相同**（防枚举）、
  禁用账号 403、注册 201 且能立刻用新账号登录并访问自己、重复注册 409、弱密码 400、坏 JSON 400、
  **64 个汉字密码 400 而不是 500**（这条是字节校验的端到端证据）。
- `AuthorizationIT`（9 条，与 `AuthIT` 共用同一个容器）：无令牌 401 + `WWW-Authenticate`、坏令牌"凭据无效"、过期令牌"凭据已过期"、
  看自己 200、看别人 403（这条同时证明 `@EnableMethodSecurity` 生效）、普通用户打管理端 403、
  管理员可列表、**禁用后旧令牌仍有效但无法重新登录**（刻意断言现状，避免误以为禁用能立即踢人）、
  **管理员禁用自己 409 且账号仍可用**（删掉这层检查，整套 admin 接口会被当场锁死）、
  **`ADMIN` 大写禁用自己仍然 409**（大小写绕过）、**`ALICE` 大写看自己仍然 200**。
- `SecurityErrorResponseIT`（5 条）：未认证 401 + `WWW-Authenticate`、普通用户 403 中文、
  **已认证的未知路径 404 中文信封**、**415 中文信封**、首页 `permitAll`。

## 7. 上生产前请自查

1. **`JWT_SECRET` 必须是真随机**，≥64 字节，走密钥管理（KMS / Vault / Secret Manager），
   不要进 Git、不要跨环境复用。配置类做了 `@Size(min = 64)`，prod profile 不给默认值——缺了就启动失败。
2. **令牌有效期**。15 分钟是常见折中；要更长的会话，用"短期 access token + 长期 refresh token"，
   并且 refresh token 要能吊销（存库、一次性使用、绑定设备指纹）。
3. **无状态令牌没有"立即失效"**。禁用账号、改角色、改密码之后，旧令牌在过期前都还有效。
   需要即时生效时：每次请求查一次用户状态（多一次查询），或维护版本号/撤销列表（多一次存储查询）。
4. **令牌放哪里**。`localStorage` 一次 XSS 就全丢；优先 HttpOnly + Secure + SameSite Cookie
   （此时必须开 CSRF 保护），或内存 + refresh token。
5. **`bob` 这类禁用只影响登录**，不给"已在线的会话"做任何处理——上生产要明确这条边界。
6. **密码策略与限流**。示例只校验长度。生产还需要：弱密码字典、登录失败次数限制/锁定、
   按 IP 与账号双维度限流（否则撞库只受 CPU 限制）。
7. **审计日志**：登录成功/失败、权限拒绝、账号启停都要留痕（谁、什么时候、从哪个 IP），
   但**日志里绝不能出现明文密码或完整令牌**。
8. **`ddl-auto` 与 `sql.init` 在生产都应为 none/never**，结构变更走迁移脚本并纳入评审。
   注意本模块的表名是 `users` / `roles` / `user_roles`——`users` 在 PostgreSQL 里是保留字，
   迁到 Postgres 必须加引号，MySQL 下正常。
9. **方法级鉴权的表达式要能被测试覆盖**。`@PreAuthorize` 写错时不会有编译错误，
   只会安静地"全放开"或"全拒绝"，所以每个表达式至少要有一条 200 和一条 403 的用例。
10. **区分认证与授权的前端契约**：401 → 清凭证去登录；403 → 提示无权限，不要跳登录页。
11. **别用 `UPDATE` 的返回值判断"记录是否存在"**。`setEnabled` 原来写 `if (mapper.updateEnabled(...) == 0) throw 404`，
    在 MySQL Connector/J 默认参数下能跑（返回匹配行数），一旦有人给连接串加上 `useAffectedRows=true`，
    "把已启用的账号再设一次启用"就返回 0 行 → 用户明明存在却 404。是否存在就用查询判，写操作只管写。
    这类差异只在真库 + 特定驱动参数下出现，单元测试永远抓不到。
12. **注册的"先查后插"不是原子的**。`countByUsername` 与 `insert` 之间有窗口，并发注册同名时唯一索引会抛
    `DuplicateKeyException`；不翻译它，第二个请求就是 500（本模块的错误处理器刻意没有 `Exception` 兜底）。
13. **禁止管理员禁用自己**。管理端只有 ADMIN 能进，禁掉最后一个 ADMIN 后没有任何接口能改回来，
    只能进库 `UPDATE users SET enabled = 1`。`AdminController` 里挡成 409，属于"状态冲突"而不是"没权限"。