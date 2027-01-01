# asura-mybatis-plus-druid-dynamic-datasource

多租户按库隔离的完整示例：请求进来带 `X-Tenant-Id`，后面的 MyBatis-Plus 操作自动落到对应租户的库，业务代码里看不到"数据源"三个字。

- `dynamic-datasource-spring-boot4-starter` 负责路由和 `@DS` 注解
- Druid 连接池 + 监控页（`/druid/index.html`）
- 三个真实 MySQL 库 `platform` / `tenant_a` / `tenant_b`，运行时可再开新租户库（`CREATE DATABASE` + 建表 + 种子）
- 关键约束都做成了可验证的行为：未知租户 404、数量上限、内置库不可删、线程上下文进出成对

## 1. 目录结构

```
src/main/java/org/asura/mybatisplus/druid/dynamic/datasource/
├── AsuraDruidDynamicDatasourceApplication.java
├── config/
│   ├── PersistenceConfig.java        # 只有 @MapperScan
│   ├── TenantProperties.java         # asura.tenant.*：header、primary、上限、连接模板
│   └── DruidMonitorConfig.java       # StatViewServlet + WebStatFilter（dynamic 下不会自动挂）
├── tenant/                           # 切库的全部机制都收在这里
│   ├── TenantContext.java            # 对 DynamicDataSourceContextHolder 的封装（栈 + callWith）
│   ├── TenantFilter.java             # 读头、校验、push、finally poll
│   ├── TenantRegistry.java           # 白名单、建池、加/删数据源、池指标
│   ├── TenantSchema.java             # 给一个库建表 + 灌种子（幂等）
│   ├── TenantBootstrap.java          # 启动时初始化配置里声明的库
│   └── exception/                    # 未知租户 / 重复 / 非法 key / 超上限
├── domain/                           # 零框架依赖
│   ├── TenantUser.java               # record，带 tenantTag 用于证明"确实切过去了"
│   └── repository/TenantUserRepository.java
├── infrastructure/persistence/       # 实体、Mapper、converter、仓储实现
├── service/                          # TenantUserService（当前库）、PlatformUserService（@DS）、TenantAdminService
│   ├── dto/                          # *Command、TenantSummary
│   └── exception/UserNotFoundException.java
├── exception/ApiException.java
└── web/                              # 三个 Controller + web/dto + ApiExceptionHandler
```

## 2. 启动

```bash
export PATH="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
mvn -B -pl asura-mybatis-plus-druid-dynamic-datasource -am -DskipTests=true clean package
java -jar asura-mybatis-plus-druid-dynamic-datasource/target/asura-mybatis-plus-druid-dynamic-datasource-1.6.11-SNAPSHOT.jar
```

端口 **8108**。启动前需要一台 MySQL 8（三个库不存在会自动建）：

```bash
docker run -d --name asura-mysql -e MYSQL_ROOT_PASSWORD=PassW0rd321 \
  -p 3306:3306 mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci
```

连接串可用 `DB_PLATFORM_URL` / `DB_TENANT_A_URL` / `DB_TENANT_B_URL` 覆盖，
运行时开库的模板是 `DB_TENANT_URL_TEMPLATE`（默认 `jdbc:mysql://127.0.0.1:3306/{tenant}?...`）。
账号密码走 `DB_USERNAME` / `DB_PASSWORD`，默认 `root` / `PassW0rd321`。

启动日志里会看到：

```
{dataSource-1,platform} inited
dynamic-datasource initial loaded [3] datasource,primary datasource named [platform]
已初始化租户库：[platform, tenant_a, tenant_b]
```

初始数据：`platform` 2 人（admin/ops）、`tenant_a` 3 人（alice/bob/carol）、`tenant_b` 1 人（dave）。

## 3. 接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| GET | `/api/users` | 当前租户的用户列表 |
| GET | `/api/users/{id}` | 详情，不存在 404 |
| GET | `/api/users/count` | 当前租户人数 |
| POST | `/api/users` | 新增，201，落当前租户库 |
| GET | `/api/platform/users` | 固定读平台库（`@DS` 演示） |
| GET | `/api/tenants` | 全部租户 + 每库人数 + Druid 池指标 |
| POST | `/api/tenants` | 运行时开一个租户库，201 |
| DELETE | `/api/tenants/{key}` | 下线租户库，204；内置库 400 |

```bash
curl -s localhost:8108/api/users                                   # platform
curl -s -H 'X-Tenant-Id: tenant_a' localhost:8108/api/users        # 3 人，tenantTag 全是 tenant_a
curl -s -H 'X-Tenant-Id: tenant_b' localhost:8108/api/users/count  # {"count":1}

# @DS 优先级：头里是 tenant_a，这里仍读平台库
curl -s -H 'X-Tenant-Id: tenant_a' localhost:8108/api/platform/users

# 运行时开租户
curl -s -X POST localhost:8108/api/tenants \
  -H 'Content-Type: application/json' \
  -d '{"key":"tenant_c","displayName":"C 公司"}'
curl -s -H 'X-Tenant-Id: tenant_c' localhost:8108/api/users
```

所有错误一律 `application/problem+json`（RFC 9457），中文标题、`detail` 里说清应该是什么、`instance` 指回请求路径：

```json
{"type":"about:blank","title":"请求方法不支持","status":405,
 "detail":"该接口只支持 GET/POST，收到 PUT","instance":"/api/tenants","supported":["GET","POST"]}
```

| 场景 | 状态码 | 标题 |
| --- | --- | --- |
| 路径不存在 | 404 | 资源不存在 |
| 路径对、方法错 | 405 | 请求方法不支持 |
| 请求体 `Content-Type` 不对 | 415 | 请求体类型不支持 |
| `Accept` 要的格式产不出来 | 406 | 无法产出客户端要求的格式 |
| 请求体不是合法 JSON | 400 | 请求有误 |
| 字段校验失败 | 400 | 请求有误（另带 `errors`） |
| 业务错（`ApiException` 家族） | 400/404/409 | 按状态码 |

三条硬约定：错误体的 `Content-Type` **写死不跟 `Accept` 走**（否则 xml/html 客户端会拿到空 body 或 Whitelabel 页面）；
过滤器层的未知租户在 MVC 之前，用同一个 `Problems` 工厂写流，和处理器出来的 404 字段集合完全一致；
状态码不认识的异常不硬翻成"请求失败"，退回标准 reason phrase。

## 4. 切库是怎么发生的

```
请求 → TenantFilter（读 X-Tenant-Id，校验存在 → push 到线程栈）
     → Controller → Service → Repository → Mapper
     → DynamicRoutingDataSource.determineDataSource() 读栈顶 key
     → 从对应 Druid 池取连接
     → 响应返回，Filter 的 finally 里 poll
```

要点：

- 仓储和 Mapper 完全不感知租户。切库发生在"拿连接"那一刻，对上层透明。
- 上下文是**栈**不是单值：`TenantContext.callWith` 可以嵌套，退出时自动回到外层，异常也回。
- 没有头时落到 `asura.tenant.primary`（同时要求与 `spring.datasource.dynamic.primary` 一致，启动时校验）。
- `@DS("platform")` 通过 AOP 在方法前后 push/poll，优先级高于请求头。它只能加在**被代理调用**的方法上：同一个类里 `this.method()` 不经过代理，注解会失效。

## 5. 事务与异步的边界

- `TenantUserService.create` 标 `@Transactional`：事务在**当前租户库**上开启，因为 Filter 已经把 key 放好了。
- **事务内再 push 另一个 key 不生效**：连接在事务开启时就绑定了，中途换 key 只是改了栈顶，拿到的还是旧连接。要跨库写，只能在事务外分开做。
- **异步线程不继承上下文**：`@Async`、`CompletableFuture` 里 `TenantContext.current()` 是 null。正确做法是提交任务前把 key 取出来，在任务里 `callWith(key, ...)`。
- 定时任务同理，用 `runWith` 显式指定，不要依赖"上一次请求留下的值"。

## 6. 运行时开租户

`POST /api/tenants` 的完整流程：校验 key → 查重 → 查上限 → 按模板建池 → `addDataSource` → 建表灌种子 → 在新库统计种子条数。任何一步失败都会回滚（移除数据源 + 关闭池），不会留下半开的连接或半成品租户。

几条刻意的设计：

- **外部输入不参与拼 JDBC URL**。原实现是 `url = "jdbc:mysql://.../" + tenantId`，等于让调用方决定连哪个库；现在只能命中 `asura.tenant.url-template` 里的 `{tenant}` 占位，账号密码来自配置。
- **key 有格式约束**（`^[a-z][a-z0-9_]{2,31}$`）与数量上限（`asura.tenant.max-tenants`），防止有人靠请求把池开满。
  上限算的是**池总数**，内置库也占名额：`max-tenants: 8` + 三个内置库 = 最多再开 5 个，不是"还能开 8 个"。
- **内置库不可删**，避免 primary 被删掉后整站查不到数据。
- **`register` / `remove` 是 `synchronized` 的。** `exists(key)` 和 `addDataSource` 之间是 check-then-act：
  不加锁时两个请求同时开同名租户，两边都查不到、都去建池，后到的会覆盖前一个注册的池；如果它建表失败，
  回滚还会把前一个刚注册好的库从路由里摘掉。串行化只关得住单进程的窗口，多进程要靠注册表落库或库级锁。
- **运维列表要能容忍坏租户。** `GET /api/tenants` 会对每个库各查一次人数，其中任何一个库连不上，
  整张列表就 500——而这张列表的唯一用途就是"看看哪个租户坏了"，等于把观察窗口也一起关掉。
  `TenantAdminService` 现在逐个租户兜异常：只有该行的 `userCount` 变成 `-1`（与池指标不可用的约定一致）并打 WARN，
  池指标来自内存、不连库，照常返回。
- **开库后统计失败要把租户撤掉。** 池子、建表、种子都已经提交，这一步再失败就是一个"接口 500、库里多了租户"的半成品，
  调用方重试还会撞 409。`TenantAdminService.register` 失败时会 `registry.remove(key)`，撤不掉就把异常挂 `suppressed`。

## 7. 容易踩的坑

**1. `@MapperScan` 指向改名前的包。**
原代码写的是 `com.spring.boot.mybatisplus...mapper`，扫不到任何 Mapper，启动即 `NoSuchBeanDefinitionException`。这类错误不会提示"包名不对"，只会说某个 Mapper 没有 bean。

**2. `spring.sql.init` 只对主数据源执行。**
用 `dynamic-datasource` 时它不会遍历每个库，漏了建表就会在第一次查询时报 `Table "t_user" not found`。所以有 `TenantBootstrap` + `TenantSchema`，启动时对每个库幂等地建表灌种子，新开的租户也走同一个方法。

**3. 池指标全是 -1。**
`DynamicRoutingDataSource#getDataSources()` 返回的是 `ItemDataSource` 包装，直接 `instanceof DruidDataSource` 永远不成立。必须 `getRealDataSource()` 再取 `active/idle/max`。这个坑在冒烟时立刻暴露：租户列表里所有池都是 `-1`。

**4. `strict: false` 时未知 key 静默落主库。**
不报错、不告警，数据写进了 platform 库，等发现时已经污染。本模块设 `strict: true`，并且 Filter 在 push 前先查存在性，两道防线。

**5. ThreadLocal 不清理会串库。**
原实现只在 `preHandle` 里 set，从不 remove。Tomcat 线程复用后，一个没带租户头的请求会读到上一个租户的数据。现在用 Filter + `finally poll()` 放在最外层，测试里专门有 `contextDoesNotLeakBetweenRequests` 守着。

**6. "先数一遍再插"不是幂等。**
`TenantSchema` 原本是 `SELECT COUNT(*)`，为 0 才灌种子。两个实例同时冷启动时都会数到 0，然后抢着插同一批种子，
后到的撞 `uk_t_user_username` 抛 `DuplicateKeyException`——而它在 `ApplicationRunner` 里跑，**整个实例启动失败**。
现在逐条 `INSERT` 各自容忍唯一键冲突：并发下真正的判据是数据库唯一键，不是那个 COUNT。
同一条经验还有一层：`SELECT COUNT(*)` 永远有值，写 `existing != null && existing > 0` 会多出一个永远走不到的分支。

**7. Druid 监控页在 dynamic 下要手动注册。**
主数据源不是 Druid 自动配置建的，`spring.datasource.druid.stat-view-servlet.*` 不一定生效。`DruidMonitorConfig` 显式注册 `StatViewServlet`（本示例限定 `127.0.0.1`）。

**8. 基础设施路径不能用裸 `startsWith` 跳。**
`shouldNotFilter` 原写 `path.startsWith("/druid") || path.startsWith("/actuator")`，`/druidx`、`/actuator-admin` 这类
未来业务路由也会被一起放过。被跳过的路径不做租户解析，`TenantContext` 为空，查询就静默落到 primary 库——是隔离开口，不是性能优化。
现在按路径段匹配（`equals(prefix) || startsWith(prefix + "/")`），并有单测守着 `/druidx/api/users` 必须参与解析。

**9. 一个租户库挂掉不该让整个运维接口挂掉。**
见 §6 的运维列表容错。判断"库不可用"和"库里有几个人"是两种语义，前者不该用异常把后者连坐。

**10. 错误响应自己也要过一次内容协商。**
`@ExceptionHandler` 返回 `ProblemDetail`/`Map` 而不显式指定 `Content-Type` 时，这具 body 仍要按请求的 `Accept` 协商：
`Accept: application/xml` 得到 **405 + 空 body**，`Accept: text/html` 得到 **Whitelabel HTML 页**，`Accept` 要的产不出来时
连 406 本身都写不出 body。错误体必须写死 `application/problem+json`（`Problems.response` 统一做），
成功响应才继续走协商——否则 406 这条分支永远走不到，因为错误自己先被协商挡死。

**11. `ProblemDetail.forStatusAndDetail` 造出来的 `type` 是 null。**
框架在序列化时会补 `about:blank`，但自己手写流（过滤器）或直接断言 `getType()` 时就是 NPE / `"type":null`。
信封工厂里显式 `setType(URI.create("about:blank"))`，`getProperties()` 也要判空——没设过附加字段时它是 null。

**12. 一个模块不要有第二种 404。**
未知租户的 404 写在过滤器里（MVC 之前，`@ControllerAdvice` 接不到），原来的实现手拼了一个 `title: "Tenant Not Found"` 的 Map，
和 `UserNotFoundException` 那条 404（`title: "Not Found"`、无 `instance`）字段集合都不一样，客户端得写两条解析。
现在过滤器也走 `Problems.of` + `Problems.write`，两边字段集合完全相同，`HttpEnvelopeIT` 里逐条比对。

**13. 路径变量类型不对，会落到 Boot 默认错误页。**
`GET /api/users/abc` 要的是 `Long`，抛出的是 `MethodArgumentTypeMismatchException`——
它既不是本模块的 `ApiException`，也**不在** Spring 自带的"已映射清单"里（那份清单只覆盖
`MethodArgumentNotValid`、`HttpMessageNotReadable`、`NoResourceFound`、405/415/406 等）。
没人接就一路落到 `/error`：`{"timestamp":...,"status":400,"error":"Bad Request","path":...}`，
英文标题、多一个 `timestamp`。而前端把 id 传成空串/字符串、把 `?size=abc` 打错，是最常见的错。
`ApiExceptionHandler` 现在显式接住它，回 400 + problem+json + `field`；`requiredType` 拿不到时
detail 写"期望类型"而不是 `null`。`HttpEnvelopeIT.typeMismatchOnPathVariable` 真打端口验证。

## 8. 测试

```bash
# 单元 92 条：不连数据库
mvn -B -pl asura-mybatis-plus-druid-dynamic-datasource -am -Dtest='!*IT' \
  -Dsurefire.failIfNoSpecifiedTests=false test

# 集成 23 条：Testcontainers 起一个 mysql:8.4，每类用独立库前缀
mvn -B -pl asura-mybatis-plus-druid-dynamic-datasource -am -Dtest='*IT' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

单测行覆盖 **370/370 = 100%**，分支 **82/82 = 100%**，方法 **128/128 = 100%**（`verify -Pcoverage`，排除 `*IT`）。

- `tenant/TenantContextTest`（5）：嵌套 push/poll、`callWith` 恢复、异常也恢复、`runWith`。
- `domain/TenantUserTest`（1）：`create` 不带 id、保留 tag。
- `tenant/TenantRegistryTest`（15）：拒绝非路由数据源/未定义 primary；key 白名单；重复 409；超上限 409；建池 URL 只换库名；建表失败回滚；内置库不可删；池指标取 Druid 真池；4 线程同开一个租户只成功一次；`ItemDataSource` 下的指标穿透；未包装的数据源按原样返回。
- `tenant/TenantSchemaTest`（4）：三个内置库的种子条数、运行时租户的 `owner` 种子、已有数据不重复灌、并发灌种子撞唯一键时跳过。
- `tenant/TenantFilterTest`（7）：请求头选库、缺头落主库、未知租户 404 problem+json、异常也清上下文、`/druid` 等路径跳过、只是前缀相似的业务路由不被放过。
- `tenant/TenantPropertiesTest` / `TenantBootstrapTest`（3+1）：内置白名单（含空配置不 NPE）、启动时逐库建表。
- `service/*Test`（5+2+6）：上下文取 tag、没有上下文拒绝写、逐库统计人数、坏租户只让该行计数为 -1、开库摘要、开库后统计失败要撤租户、撤销失败不盖原异常。
- `infrastructure/persistence/*Test`（4+2）：自增 id 回填、命中/未命中、字段往返。
- `web/WebApiTest`（9）：三个控制器的状态码、problem+json、字段校验 errors。
- `web/ApiExceptionHandlerTest`（13）：404/400 映射、`errors` 结构、缺省提示兜底；404 未知路径、405（含"服务端也不知道支持什么"）、415、406、坏 JSON 五条框架异常；响应头写死 problem+json。
- `web/ProblemsTest`（4）：中文标题表、`type` 不为 null、过滤器写的错误体字段集合、没有 `instance`/附加字段时不写空壳。
- `config/DruidMonitorConfigTest` / `PersistenceConfigTest`（2+1）：监控页与 Mapper 扫描。
- `AsuraDruidDynamicDatasourceApplicationTest`（1）：`main` 委托给 `SpringApplication`。
- `TenantRoutingIT`（7）：三库隔离、缺头落主库、写入只落当前库、未知租户 404、`@DS` 压过请求头、上下文不泄漏、20 个并发任务各查各库。
- `TenantAdminIT`（6）：开库带表带种子、重复 409、非法 key 400、下线后 404、内置不可删、租户列表的人数与池指标。
- `HttpEnvelopeIT`（8）：真打 8108 端口验四条框架错——404（含 `Accept: text/html`）、405（含 `Accept: application/xml`）、415、406、坏 JSON、未知租户与业务 404 同形状。
- `TenantLimitIT`（1）：上限 409。单独一个类，因为它会把租户数顶到上限，和别的用例共享上下文会互相污染。

IT 基座 `AbstractTenantIT` 起一个 `mysql:8.4` 容器（root 账号，因为运行时开库要 `CREATE DATABASE`），
每个 IT 类用独立库前缀（`it_route_*` / `it_admin_*` / `it_limit_*`），顺序打乱、单跑一条都成立；
Docker 不可用时整类跳过。

## 9. 上生产前请自查

- 口令与连接串从环境变量/密钥管理取，别写进 yaml；租户库连接信息最好加密存储。
- `/druid/*` 必须加鉴权或只在内网暴露，`allow` 列表别配 `*`。
- 每个租户一个池，池的 `max-active` 要按"租户数 × 单池上限"核算总量，别把数据库连接打满。
- 租户库的建表/升级交给 Flyway/Liquibase，不要在应用启动时跑 DDL。
- 异步任务、消息消费、定时任务都要显式带上租户 key，不要依赖线程上下文"应该还在"。
- 删除租户库是危险操作，真实系统应改为"标记停用 + 延迟物理删除"，并保留审计。