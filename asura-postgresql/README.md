# asura-postgresql

PostgreSQL + MyBatis-Plus 的生产级用法：多租户、逻辑删除、乐观锁、自动填充、分页、
自定义 SQL、jsonb 字段、幂等导入、跨表事务、Flyway 建表脚本。

## 1. 目录结构

按"职责单一"分包：租户相关的东西集中在一处，别散在 support 里当杂物间。

```
org.asura.postgresql
├── config
│   ├── AsuraDataProperties       # 单页上限、默认租户
│   └── MybatisPlusConfig         # 拦截器链：多租户 → 分页 → 乐观锁 → 防全表攻击
├── tenant                        # 多租户这一件事的全部代码
│   ├── TenantContext             # ThreadLocal 上下文
│   ├── TenantFilter              # 从 X-Tenant-Id 写入上下文
│   ├── AsuraTenantLineHandler    # 给 SQL 自动补 tenant_id
│   └── AuditMetaObjectHandler    # 填充租户与审计时间
├── converter/AddressTypeHandler  # jsonb <-> Address
├── domain/{Company,Employee,Address,IndustryStat}
├── mapper/{CompanyMapper,EmployeeMapper}
├── service
│   ├── {CompanyService,EmployeeService}
│   └── exception/                # 5 个业务异常，与 service 分开
└── web
    ├── {CompanyController,EmployeeController,ApiExceptionHandler,PageResult}
    └── dto/                      # 3 个请求体
```

## 2. 启动

```bash
docker run -d --name asura-pg -p 5432:5432 \
  -e POSTGRES_DB=asura -e POSTGRES_USER=postgres -e POSTGRES_PASSWORD=postgres \
  postgres:16-alpine
mvn -pl asura-postgresql -am spring-boot:run
```

端口 8094。表结构由 `db/migration/V1__init.sql` 在启动时自动执行（Flyway），不用手工建表。
连接串/账号走环境变量：`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`DB_POOL_SIZE`。
`DB_PASSWORD` 的默认值是 `postgres`——那是 `postgres` 官方镜像的默认口令，只为本地演示开箱即跑，
生产环境必须用环境变量覆盖。

## 3. 接口

所有请求都可以带 `X-Tenant-Id` 指定租户，不带则用默认租户 `tenant_000000`。

| 场景 | 命令 |
| :--- | :--- |
| 新增 | `curl -X POST localhost:8094/companies -H 'Content-Type: application/json' -H 'X-Tenant-Id: t1' -d '{"name":"云储科技","industry":"IT","salaryBudget":1200000.00,"address":{"province":"浙江省","city":"杭州市","street":"文一西路 100 号"}}'` |
| 查询 | `curl localhost:8094/companies/1 -H 'X-Tenant-Id: t1'` |
| 分页过滤 | `curl "localhost:8094/companies?industry=IT&keyword=云储&page=1&size=10" -H 'X-Tenant-Id: t1'` |
| 局部更新 | `curl -X PUT localhost:8094/companies/1 -H 'Content-Type: application/json' -H 'X-Tenant-Id: t1' -d '{"industry":"金融"}'`（不传的字段不动；传了 `""` 或纯空白 → 400） |
| 删除（有员工会被拒） | `curl -X DELETE localhost:8094/companies/1 -H 'X-Tenant-Id: t1'` |
| 行业聚合 | `curl localhost:8094/companies/stats -H 'X-Tenant-Id: t1'` |
| jsonb 查城市 | `curl localhost:8094/companies/city/杭州市/count -H 'X-Tenant-Id: t1'` |
| 幂等导入 | `curl -X POST localhost:8094/companies/batch -H 'Content-Type: application/json' -H 'X-Tenant-Id: t1' -d '[{"name":"A","industry":"IT","salaryBudget":1}]'`（重复提交返回 `{"inserted":0}`） |
| 入职 | `curl -X POST localhost:8094/employees/companies/1 -H 'Content-Type: application/json' -H 'X-Tenant-Id: t1' -d '{"name":"张三","salary":20000}'` |
| 调动 | `curl -X PUT localhost:8094/employees/1/company/2 -H 'X-Tenant-Id: t1'` |

## 4. 容易踩的坑

**`@MapperScan` 的包名**。原模块写的是 `com.spring.boot.postgres.dao.mapper`，与代码实际包
`org.asura.postgresql.dao.mapper` 不一致，Mapper 从未注册成功，一调用就报 "Invalid bound statement"。
包名改了要把这里一起改。

**Boot 4 把自动配置拆成了独立模块**。只引 `flyway-core` 不会自动执行迁移，控制台一条日志都没有，
表照样不存在；必须同时引 `org.springframework.boot:spring-boot-flyway`。同类情况还有
`spring-boot-jdbc`、`spring-boot-mongodb` 等，Boot 4 项目里遇到"配置写了但完全不生效"，
先查对应模块在不在 classpath。

**逻辑删除对 `boolean` 列要显式指定值**。MyBatis-Plus 默认用 0/1 表示未删/已删，
在 PostgreSQL 上会拼成 `deleted = 1`，直接报 `operator does not exist: boolean = integer`。
本模块用 `@TableLogic(value = "false", delval = "true")`。

**自定义 SQL 不会自动带逻辑删除条件**。`BaseMapper` 的方法会自动加 `deleted = false`，
XML 里手写的 SQL 不会，必须自己写，否则删掉的数据还能查出来。

**唯一索引要带 `where deleted = false`**。否则逻辑删除一条记录后，同名记录永远无法再创建，
提示"重复键"却查不到任何数据，非常难排查。

**`ON CONFLICT` 的推断条件要和唯一索引完全一致**。索引是
`(tenant_id, name) where deleted = false`，SQL 就必须写
`on conflict (tenant_id, name) where deleted = false do nothing`，少写 `where` 会报
"there is no unique or exclusion constraint matching the ON CONFLICT specification"。

**jsonb 写入必须用 `PGobject`**。直接 `setString` 会被当成 varchar，报类型不匹配，
见 `AddressTypeHandler`。

**多租户和异步**。`TenantContext` 是 ThreadLocal，`@Async`、线程池、定时任务里取不到，
要么用 TaskDecorator 透传，要么把租户显式作为参数。

**乐观锁返回的是 0 行而不是抛异常**。`updateById` 影响行数为 0 只说明版本对不上，
业务层必须自己判断并抛冲突，否则会出现"更新成功"的假象。

**`@Valid` 写在 `List` 上不会校验元素**。`@Valid @RequestBody List<CreateCompanyRequest>` 只校验 List 本身
（没有任何约束），里面的元素一个都不查：空名称能插进库（列是 `not null`，空串不算 null），
超长名称会撞列宽变成 500。必须写成 `List<@Valid CreateCompanyRequest>`，
失败时抛的是 `HandlerMethodValidationException`（Spring 7 的内建方法校验），
和 `@RequestBody` 字段校验走的 `MethodArgumentNotValidException` 是两个入口，异常出口两个都要接。

**兜底 `@ExceptionHandler(Exception.class)` 会把 4xx 洗成 500**。Spring MVC 自己的客户端错误
（404 路径不存在、405 方法不支持、方法参数校验失败）都实现了 `ErrorResponse` 且自带正确状态码，
一律 `return 500` 等于告诉调用方"服务端故障"。兜底里先判断 `instanceof ErrorResponse && is4xxClientError()`，
按原状态码返回，剩下的才记 error 日志。

**但"状态码对"不等于"文案对"，404/405/415 仍要显式接。** 走 `ErrorResponse` 转发时，`detail` 是 Spring 的
英文原话（`No static resource no-such.`、`Method 'DELETE' is not supported.`），`title` 也是英文
（`Not Found` / `Method Not Allowed`），而同一个接口树的业务错误是 `{"title":"资源不存在"}`——前端按 `title`
展示就会中英混排、要分两套。现在三条各有一个显式 handler，中文 title + 点名具体路径/方法/Content-Type；
`ErrorResponse` 转发留着做剩下的 4xx（例如 406 内容协商失败）的安全网。
`HttpErrorShapeIT` 就是钉这一层的：它断言的是 body 里的中文 title 与具体值，不只断言状态码。

**LIKE 的用户输入要转义**。`name like concat('%', #{keyword}, '%')` 里用户输入一个 `%` 就是全表扫描，
输入 `_` 会匹配任意单字符，两者都不报错、只返回错误结果。搜索词过一遍 `LikePatterns.escape`，
SQL 里配 `escape '\'`（XML 里写成 `escape '\'`，PostgreSQL 字符串字面量里就是一个反斜杠）。

**请求头里的租户要校验形态**。`X-Tenant-Id` 直接进 `tenant_id varchar(32)`：超长的会在 insert 时撞列宽变 500，
带空格/引号的能写进去却永远匹配不到。`TenantFilter` 现在只放行 `[A-Za-z0-9_-]{1,32}`，
其余直接 400。要注意这只是格式校验——**租户的可信边界在认证层**，生产不能无条件信任请求头。

**分页要有上限**。`PaginationInnerInterceptor#setMaxLimit` 和 `overflow=false` 都设了：
前者防 `size=100000`，后者让超界页码返回空页而不是偷偷回到第一页。

**部分更新的"null = 不动"和 `@NotBlank` 是冲突的**。`UpdateCompanyRequest` 的字段为 null 表示这个字段不改，
可 `@NotBlank` 连 null 一起拒绝，于是给更新接口只留了 `@Size(max)`——`PUT /companies/1 {"name":""}` 返回 200
把名字清成空串，创建时的那层完整性校验被整条绕过。后果不是"一个字段变空"：行业统计里多出一个
`"industry":""` 的分组，两家公司都改成空名后第二家撞 `uk_company_tenant_name` 报 409「同名记录已存在」，
运维看到的是"重名"而不是"有人把名字清空了"。办法是换成 `@Pattern(regexp = "(?s).*\\S.*")`：
它对 null 放行（表示不改）、对空串和纯空白拒绝，正好是"可省略但不可为空"。

**jsonb 列没有 schema 约束，读方向必须容错**。库里可能躺着 `'"abc"'`、`'[1,2]'`、`'123'` 这类非对象值
（历史迁移、别的写入方、直接改库）。`AddressTypeHandler` 原来直接 `readValue`，抛出的
`MismatchedInputException` 会让 MyBatis 整行 `ResultMapException`，一层层变成 500——**一行坏地址毁掉整页列表**，
而这一页里其它公司本身是好的。现在解析失败按"没有地址"降级返回 null，并打一条带原始值（截断 120 字符）的
warn 供排查：公司的名称、行业、预算照常可用，坏数据在响应里可见为 `address: null`。
判断依据是"这条数据能不能提供价值"：会话读坏了可以当不存在，公司不能——所以这里降级而不是 404。

**逻辑删除下外键拦不住"员工挂在已删除公司下"，必须靠行锁串行化**。`company.deleted` 上有 `@TableLogic`，
`deleteById` 发的是一条 `UPDATE company SET deleted = true`——公司行一直在，`employee.company_id`
的外键检查永远通过，任何"先数员工、再删公司"的实现都能被并发插入穿透。两个方向各要一把锁：
`CompanyService.delete` 在数员工之前对该公司行 `SELECT ... FOR UPDATE`，`EmployeeService.hire`
在读公司时用 `FOR SHARE`。两者互斥之后只有两种合法结局——入职方先提交则删除方数到 1（409），
删除方先提交则入职方的锁定读按 `deleted = false` 重新判定后 404。注意这把锁**必须**是锁定读：
普通 `SELECT` 读的是快照，`UPDATE` 拿的 `FOR NO KEY UPDATE` 与插入时外键要的 `FOR KEY SHARE` 并不冲突，
挡不住任何东西。`EmployeeTransactionIT` 的两个 `shouldReject...When...CommitsFirst` 就是这两条的手型，
摘掉锁立刻变红。



## 5. 测试

```bash
mvn -pl asura-postgresql -am verify -Pintegration
```

115 条单元测试（行 258/258 = 100%，分支 75/75 = 100%）+ 31 条集成测试。集成测试继承
`AbstractPostgresIntegrationTest`（Testcontainers 起 `postgres:18-alpine`，Flyway 自动建表）：
- `HttpErrorShapeIT`（6）：真起 Tomcat 验 404/405/415/400 与业务 404 的**状态码 + problem+json 内容**
  ——只断言状态码挡不住"状态对、文案漂"（本模块的兜底一直能保状态码，漂的是 title/detail 的语言）；
  另有一条端到端验"PUT 把必填字段改成空白"是 400 且库里原名不变
- `CompanyCrudIT`（9）：主键回填与审计字段、分页过滤、单页上限、乐观锁拦截、逻辑删除后同名重建、自定义 SQL 分页
- `CompanyQueryIT`（7）：行业聚合、jsonb 按城市查询、`ON CONFLICT` 幂等导入、导入租户来源、
  keyword 里的 `%` / `_` 按字面量匹配（不转义时一个百分号就是全表）、
  一条脏 address 不毁整页（其余公司照常返回，坏的那条地址为 null）
- `EmployeeTransactionIT`（6）：有员工禁止删公司、预算不足整体回滚、目标公司不存在 404、正常调动，
  外加两个并发方向（删除先提交 → hire 404；入职先提交 → delete 409），摘掉行锁立刻红
- `TenantIsolationIT`（3）：跨租户不可见、跨租户改不动、缺租户上下文报错

单元测试按层分布：`CompanyServiceTest`（16）、`CompanyControllerTest`（18）、`EmployeeControllerTest`（5）、
`EmployeeServiceTest`（9）、`ApiExceptionHandlerTest`（20）、`TenantFilterTest`（10）、`TenantContextTest`（3）、
`AuditMetaObjectHandlerTest`（6）、`AsuraTenantLineHandlerTest`（4）、`AddressTypeHandlerTest`（8）、
`MybatisPlusConfigTest`（5）、`LikePatternsTest`（5）、`AsuraPostgresApplicationTest`（6）。

## 6. 上生产前请自查

- 连接池上限 × 实例数 < 数据库 `max_connections`，留 20% 余量。
- 索引：按实际查询条件建，用 `explain (analyze, buffers)` 验证；本模块的业务索引都带
  `where deleted = false` 的部分索引，注意查询条件要能命中。
- 长事务：事务里不要做 HTTP 调用/发消息；设置 `default-statement-timeout` 兜底。
- 迁移脚本只增不改，改名/删列走"先加新列、双写、再删旧列"。
- 敏感配置全部走环境变量；`logging.level.*.mapper=debug` 在生产要关掉，SQL 参数里有用户数据。
- 原模块用的 p6spy（SQL 打点）已移除：它的价值主要是慢 SQL 和参数回放，直接用 MyBatis 的
  `logging.level` + 数据库侧 `pg_stat_statements` 更省事，也少一层驱动代理。