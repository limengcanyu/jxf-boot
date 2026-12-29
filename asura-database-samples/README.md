# asura-database-samples

**同一张表、同一个领域模型，用四种数据访问方式各写一遍**：`JdbcClient`、Spring Data JPA、jOOQ、R2DBC。
换一个 profile 就换一整套实现，控制器、服务、领域对象、建表脚本、种子数据一行不动。

这个模块要回答的问题不是"JPA 怎么配"，而是**同一件事换四种写法，到底差在哪、又会在哪里不一致**。
差别都落在具体位置上，不是抽象的风格偏好：

- 写操作返回什么：`JdbcClient`/JPA/jOOQ 给 `int`，R2DBC 的 `rowsUpdated()` 给 `Long`；
- 事务怎么写：三套阻塞实现用 `@Transactional`，R2DBC 得用 `TransactionalOperator`，所以本模块的响应式路径**不用声明式事务**；
- 异常怎么翻：阻塞侧 Spring 用 SQL 状态码翻译成 `DataAccessException` 家族，R2DBC 只翻译已注册的 SQLState，
  未映射的会变成 `UncategorizedR2dbcException` 直接穿透到 500；
- 主键怎么取回：交给数据库自增，四种写法各自取回生成键的方式都不同。
  所以本模块把主键交给 `IdGenerator`，让差异只留在"数据访问方式"这一层。

端口 `8112`，四套都连本机真实 MySQL 8.4（同一实例、同一个 `asura_samples` 库）。启动前先起库：

```bash
docker run -d --name asura-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

## 1. 它演示了什么

| profile | 实现 | 关键写法 | 实测 |
| --- | --- | --- | --- |
| `jdbc` | `spring-boot-starter-data-jdbc` 的 `JdbcClient` | 手写 SQL + 方法引用做行映射 | CRUD 全通 |
| `jpa` | Spring Data JPA + Hibernate | 实体映射 + `JpaRepository` + 派生查询 | CRUD 全通（`ddl-auto=validate` 顺带校验映射） |
| `jooq` | jOOQ DSL | 用 `DSL` 拼类型安全的 SQL | CRUD 全通 |
| `r2dbc` | Spring Data R2DBC + `DatabaseClient` | `Mono/Flux` 全链路，`StepVerifier` 断言 | CRUD 全通 |

四套的 HTTP 行为逐条实测一致（同一组 curl，只换端口上的 profile）：

```
engine=200  list=200  create=201  put=200  put409=409  dup409=409  bad400=400  del=204  after=404
```

配套钉住的四件事，都在 IT 里：

- **行为契约可以共用一套用例**：`AbstractUserRepositoryIT` 是抽象基类，三个阻塞子类继承它、各挂一个 profile。
  某一套实现行为跑偏，对应子类就红——这是"四种写法有没有差异"最硬的证据。
- **响应式接口不能冒充阻塞接口**：`ReactiveUserRepository` 与 `UserRepository` 是两套契约，
  合并只能在调用方 `block()`，把响应式又退化回阻塞。连"影响行数"的类型都不一样（`Long` vs `int`）。
- **Spring MVC 直接返回 `Mono`/`Flux` 是可行的**：`ReactiveUserController` 跑在 Servlet 容器上，
  没有引入 WebFlux，Mono/Flux 由 MVC 的 ReactiveAdapter 桥接。响应式数据访问不必捆绑响应式 Web 栈。
- **唯一约束是最后一道闸，不是第一道**：`create` 里"先查 email 再插"在并发下拦不住，
  两道闸都要有——应用层预检给 409，DDL 唯一索引兜底再翻成 409（`DataIntegrityViolationException` 处理器）。

## 2. 目录结构

```
org/asura/database
├── AsuraDatabaseSamplesApplication
├── domain/
│   ├── User                        record + 构造校验（id/name/age/email 长度）
│   └── repository/
│       ├── UserRepository          阻塞契约：返回值是 int / List / Optional
│       └── ReactiveUserRepository  响应式契约：Mono/Flux，写操作返回 Mono<Long>
├── service/
│   ├── UserService                 @Profile("!r2dbc")
│   ├── ReactiveUserService         @Profile("r2dbc")
│   └── dto/CreateUserCommand       服务层入参，与 web 层请求体解耦
├── infrastructure/
│   ├── jdbc/JdbcUserRepository     JdbcClient + 方法引用行映射
│   ├── jpa/                        UserEntity / UserJpaRepository / JpaUserRepository
│   ├── jooq/JooqUserRepository     DSL.using(configuration)
│   └── r2dbc/R2dbcUserRepository   DatabaseClient + 按列序号取值
├── util/IdGenerator                AtomicLong，从 1000 起
├── exception/                      ApiException / ResourceNotFoundException / ConflictException
└── web/
    ├── UserController              /api/users
    ├── ReactiveUserController      /api/reactive/users
    ├── EngineController            /api/engine
    ├── ApiExceptionHandler         ProblemDetail（400/404/409/500）
    └── dto/                        CreateUserRequest / UserResponse
```

配置与 SQL：

```
resources/
├── application.yaml                端口 8112、默认 profile、统一 sql.init
├── application-{jdbc,jpa,jooq,r2dbc}.yaml
└── db/schema.sql + db/data.sql     四种实现共用一份表结构与种子
```

## 3. 四套实现怎么切换

```bash
# 换 profile 就换实现，代码一行不动
java -jar asura-database-samples/target/asura-database-samples-*.jar --spring.profiles.active=jdbc
java -jar asura-database-samples/target/asura-database-samples-*.jar --spring.profiles.active=jpa
java -jar asura-database-samples/target/asura-database-samples-*.jar --spring.profiles.active=jooq
java -jar asura-database-samples/target/asura-database-samples-*.jar --spring.profiles.active=r2dbc
```

切过去之后先打 `GET /api/engine` 确认，它直接读 `Environment.getActiveProfiles()`：

```json
{"engine":"r2dbc","profiles":["r2dbc"]}
```

profile 之间靠 `spring.autoconfigure.exclude` 隔离。**这不是可选优化，是必要条件**：
四个 starter 都在 classpath 上，谁都不会自动让位。`r2dbc` 那套尤其要关掉
`DataSourceAutoConfiguration`——`DataSource` 一旦被建出来，JPA 和 jOOQ 会跟着起来，
然后各自去建自己的连接工厂，上下文里同时住着两套数据访问。

| profile | 关掉的自动配置 |
| --- | --- |
| `jdbc` | HibernateJpa / DataJpaRepositories / Jooq / R2dbc / DataR2dbcRepositories |
| `jpa` | DataJdbcRepositories / Jooq / R2dbc / DataR2dbcRepositories |
| `jooq` | HibernateJpa / DataJpaRepositories / DataJdbcRepositories / R2dbc / DataR2dbcRepositories |
| `r2dbc` | DataSource / DataJdbcRepositories / HibernateJpa / DataJpaRepositories / Jooq |

类全名按 Boot 4.2 的包路径写（`org.springframework.boot.jdbc.autoconfigure.*`、
`org.springframework.boot.hibernate.autoconfigure.*`、`org.springframework.boot.data.jpa.autoconfigure.*`、
`org.springframework.boot.jooq.autoconfigure.*`、`org.springframework.boot.r2dbc.autoconfigure.*`、
`org.springframework.boot.data.r2dbc.autoconfigure.*`）。Boot 3 的包名（`...autoconfigure.jdbc.DataSourceAutoConfiguration`）
在 Boot 4 里已经搬走，照抄旧教程启动就 `ClassNotFoundException`。

## 4. 启动与接口

```bash
mvn -q -pl asura-database-samples -am -DskipTests clean package
java -jar asura-database-samples/target/asura-database-samples-1.6.10-SNAPSHOT.jar
```

阻塞三套（`jdbc` / `jpa` / `jooq`）挂 `/api/users`：

| 方法 | 路径 | 返回 |
| --- | --- | --- |
| GET | `/api/users` | 200，用户列表 |
| GET | `/api/users/count` | 200，总数 |
| GET | `/api/users/{id}` | 200 / 404 |
| POST | `/api/users` | 201 + `Location: /api/users/{id}` / 400 / 409 |
| PUT | `/api/users/{id}` | 200 / 400 / 404 / 409 |
| DELETE | `/api/users/{id}` | 204 / 404 |

`r2dbc` 挂 `/api/reactive/users`，同一组语义，返回 `Mono`/`Flux`（`count` 也返回 `Mono<Long>`）。
路径分开是为了让"同一请求打到两套实现"在 curl 里看得见，不是为了绕开冲突。

另有 `GET /api/engine`，四套 profile 下都挂在同一个路径，返回当前生效的 profile。
`count` 跟着各自主路径走：阻塞侧 `/api/users/count`，r2dbc 下 `/api/reactive/users/count`。

错误体统一是 RFC 9457 `ProblemDetail`，`title` 与 `detail` 都是中文：

```json
{"title":"参数校验失败","status":400,"detail":"请求参数校验失败","name":"name 不能为空","age":"age 不能大于 150"}
```

框架自己抛的错误也一样（`404` / `405` / `415` / `406` / 路径变量类型不对 / 坏 JSON）：

```
GET  /api/nope              → 404 {"title":"资源不存在","detail":"资源不存在：/api/nope"}
POST /api/users/1           → 405 {"title":"请求方法不支持","detail":"请求方法不支持：POST"}
POST text/plain             → 415 {"title":"Content-Type 不支持","detail":"Content-Type 不支持：text/plain;charset=UTF-8"}
Accept: application/xml     → 406 {"title":"无法满足 Accept","detail":"Accept 无法满足：该路径只提供 application/json"}
GET  /api/users/abc         → 400 {"title":"请求参数不合法","detail":"参数 id 的值 [abc] 类型不合法"}
POST body `{bad`            → 400 {"title":"请求体格式错误","detail":"请求体无法解析，请检查 JSON 格式与字段类型"}
```

数据完整性错误分两种，因为责任方不同：唯一键冲突是「资源已存在」（409，换个邮箱就行），
其它完整性错误（超长、非空、CHECK）是「你给的值不合规」（400）。见第 6 节第 4 条。

## 5. 四种写法各差在哪

**`jdbc`：`JdbcClient` 是 Boot 3.2 起对 `JdbcTemplate` 的收敛版，不是新 API。**

```java
return jdbcClient.sql("SELECT id, name, age, email FROM sys_user ORDER BY id")
        .query(JdbcUserRepository::mapRow)
        .list();
```

没有 SQL 字符串拼接、没有 `RowMapper` 匿名类，行映射是一个静态方法。注意它**没有
`query(Class<T>, RowMapper<T>)` 这种重载**，返回值由 `query(RowMapper)` 决定，写成两个参数编译不过。

**`jpa`：表由 `schema.sql` 建，`ddl-auto` 用 `validate`。**

`validate` 会拿实体映射去核对真实表结构，不一致就在启动时失败。比 `none` 安全：
`none` 下字段名写错只会在第一次查询时炸，`update` 下则会让 Hibernate 悄悄改表——示例里两种都不该出现。
`open-in-view` 关掉，避免"视图层还在拿 Session"这种隐式懒加载。

**`jooq`：`DSLContext` 由 Boot 自动装配，仓储里只需要拼查询。**

```java
return dsl.select(USER.ID, USER.NAME, USER.AGE, USER.EMAIL)
        .from(USER)
        .orderBy(USER.ID)
        .fetch(JooqUserRepository::mapRecord);
```

**`r2dbc`：取值按列序号，不按列名。**

```java
private static User mapRow(Row row, RowMetadata metadata) {
    return new User(row.get(0, Long.class), row.get(1, String.class),
            row.get(2, Integer.class), row.get(3, String.class));
}
```

R2DBC 驱动的列名大小写由数据库决定：MySQL 给的是小写（`id`、`name`），换成别的库可能是大写。
按名字取就得跟着库改代码；按序号取与方言无关。这是 R2DBC 与 JDBC 最实际的差异之一。

## 6. 容易踩的坑（全部本轮实测）

1. **R2DBC 与 JDBC 是两套驱动、两套 URL**。JDBC 是 `jdbc:mysql://...`（`mysql-connector-j`），
   R2DBC 是 `r2dbc:mysql://...`（`io.asyncer:r2dbc-mysql`），参数也不通用（R2DBC 用 `sslMode=DISABLED`，
   没有 `createDatabaseIfNotExist`）。所以 IT 里先统一建库，再分别注入两种 URL。
2. **`rowsUpdated()` 返回 `Long`**，不是 `Integer`。响应式契约的 `insert`/`update`/`deleteById` 因此都是 `Mono<Long>`，
   与阻塞契约的 `int` 不同——想统一成同一个接口就必须装箱拆箱，反而失真。
3. **`JdbcClient` 没有 `query(Class<T>, RowMapper<T>)`**，第一版照 `JdbcTemplate` 的习惯写，编译期就红。
4. **`DataIntegrityViolationException` 要拆成两种，不能一律 409**。`PUT` 把 email 改成别人占用的值时，
   服务层的"新 email 是否存在"预检查不到（它查的是别人的行，改的是自己的行），最终由唯一索引拦下——
   这是 409。但**字段超长**也抛同一个异常家族：31 个字符的姓名（DDL 是 `VARCHAR(30)`）原来回
   `409「数据冲突，请检查唯一字段」`，提示直接把调用方引到"改邮箱"的错误方向。现在按异常类型拆开：
   `DuplicateKeyException` → 409「email 已存在」，其它 `DataIntegrityViolationException` → 400
   「字段值不合法：长度超出或违反约束」。
5. **不是所有数据库错误都能翻译，而且两套驱动的分类不同**。唯一约束两边都能翻成 `DuplicateKeyException`；
   但 `22001`（字符串超长）在 JDBC 侧是 `DataIntegrityViolationException`（我们回 409），
   在 r2dbc-mysql 侧被 `ConnectionFactoryUtils` 翻成 `DataAccessResourceFailureException`（回 500）。
   同一个请求、同一张表、同一个约束，两个 profile 给两个状态码——这正是第 5 节说的"差异会落在具体位置上"。
   修法不是给 handler 打补丁，而是把长度挡在请求体（`@Size(max = 30)`）与领域对象（`User` 构造器）里，
   `ReactiveUserApiIT` 钉住"r2dbc 下超长也是 400，不是 500"。
6. **响应式测试不能用 `@Transactional` 回滚**。信号是异步的，事务边界跟不上 `StepVerifier`；
   `R2dbcEngineIT` 用 `@BeforeEach` 删掉自己造的行（`id >= 1000`），只留种子 1~3，
   断言"总数"才是确定的。
7. **`email VARCHAR(50)` 装不下测试邮箱**。UUID 拼出来的 `it-<uuid>@example.com` 是 51 字符，
   r2dbc 版前缀更长到 57，首跑红了 11 条。列宽统一放到 `VARCHAR(120)`，领域对象加同样的长度校验，
   两边对齐后再也没有"改环境下就红"的情况。
8. **响应式里"先查后写"没有事务包裹**。`ReactiveUserService.create` 的查询与写入之间是空的，
   并发下两个请求可能同时通过预检，最终靠唯一索引兜底。真要用响应式事务得引 `TransactionalOperator`，
   本模块不引，写进了第 8 节的待补清单。
9. **重打包必须 `clean`**。`target/classes` 里的旧 `application-*.yml` 会被打进 jar，
   只 `package` 会用到上一版配置——本轮实测过一次：r2dbc 仍去连已经被删掉的 postgres 配置。
10. **`spring.sql.init` 在每个 profile 下只有一个初始化器在跑**，因为其它数据访问的自动配置已经关掉。
    这不代表脚本可以不做幂等：`schema.sql` 第一行就是 `DROP TABLE IF EXISTS`，
    同一个 JVM 里多个测试上下文共用库名时才不会撞主键——IT 直接给每个上下文分一个 database，双保险。
11. **MySQL 的 `getSchema()` 返回 null**，"库"在 catalog 里。任何按库枚举元数据的代码都要同时传 catalog 和 schema，
    否则会跨到同实例的其他库（这个坑在 `asura-shardingsphere` 已经踩过一次）。
12. **`@Size` 的上限必须与 DDL 的列宽逐字对齐**。`name VARCHAR(30)` 配 `@Size(max = 30)`、
    `email VARCHAR(120)` 配 `@Size(max = 120)` 加 `User` 构造器里同一组判断。少一处，超长就落到库里，
    而库里怎么翻异常取决于驱动（见第 5 条）。判据不是"加了校验"，是"31 字符的姓名在四个 profile 下都是 400"。
14. **`JpaRepository.save()` 对"主键非空"的实体一律走 merge，`insert` 会变成静默 UPDATE**。
    四套实现里只有 JPA 这样：主键由应用侧生成（`IdGenerator`，永远非空），`SimpleJpaRepository.save`
    只看 `isNew(entity)`（Long 主键非空即 false）→ `merge` → 行已存在就 UPDATE，把别人的记录覆盖掉
    还返回成功；JDBC / jOOQ / r2dbc 这时都抛唯一键冲突。本轮实测：同一条已有 id 的记录各插一次，
    前三套抛 `DuplicateKeyException`，JPA 返回 1 且原行 `name` 从"探针"变成"覆盖"（数据丢了）。
    修法是让实体实现 `Persistable`，由调用方显式指定 `isNew`：`insert` 置 true 走 `persist`（真 INSERT），
    `update` 置 false 走 `merge`。**不能靠"主键是否为空"判断新增**——应用生成主键时这个判断永远为假。
15. **Hibernate 的约束违反不会细分成 `DuplicateKeyException`，它永远是父类**。
    JPA 这条路上 `ConstraintViolationException` 被翻成 `DataIntegrityViolationException`，
    而 handler 对父类回 400（"字段值不合法"）、对子类回 409（"已存在"）——于是同一个主键冲突，
    JPA 回 400、另外三套回 409。修法是在 JPA 仓储里按 MySQL 的 `errorCode == 1062`（ER_DUP_ENTRY）细分，
    其它完整性错误（22001 超长）原样抛出。**别图省事把 `DataIntegrityViolationException` 一律转 409**：
    那正是第 4 条那个坑（31 个字符的姓名被告知"邮箱重复"）。
16. **"改邮箱撞车"在四套实现里原来给出两个状态码**。`PUT` 把 email 改成别人已占用的值时，
    `create` 那道"新 email 是否存在"的预检管不到（改的是自己的行），最终由唯一索引拦。拦下来的异常
    各家翻译层不一样：JDBC/jOOQ/r2dbc 给 `DuplicateKeyException`（409，但文案是 handler 里写死的
    "email 已存在，请换一个邮箱"，不带具体值），**JPA 只给父类 `DataIntegrityViolationException`**
    （handler 判 400「长度超出或违反约束」——调用方会去改字段长度，永远改不对）。实测：同一个请求打
    `JpaEngineIT` 回 400、打 `JdbcEngineIT` 回 409。修法是把唯一性检查提到 `UserService` /
    `ReactiveUserService` 的 `update` 里（判"这个 email 属于别人"而不是"这个 email 存在"，
    自更新才不会被自己挡住），`JpaUserRepository.update` 再把 1062 细分一次兜并发窗口。
    注意断言要断言**业务异常 + 状态码**，只断言"抛了异常"的话 `DuplicateKeyException` 也能满足，
    而这正是两套实现分叉的地方。

13. **Jackson 默认会把 `30.9` 静默截成 `30` 交给 `@Min/@Max`**。`age` 是 `Integer`，浮点输入在反序列化阶段就被
    截断，校验注解轮不到，客户端也拿不到错误——数据库里就多了一个 30 岁的人。关掉
    `spring.jackson.deserialization.accept-float-as-int` 后，`{"age":30.9}` 是 400，且 body 里带 `age` 字段名。

## 7. 测试

```bash
# 单元测试 105 条（不启 Spring、不连库）
mvn -B -pl asura-database-samples -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test
#   领域/异常/请求体 15；两个 Service 22；两个 Controller + 异常处理 30；四个仓储 + 实体 33；启动类/工具 2
#   仓储用 mock（JdbcClient / JpaRepository / DatabaseClient 链）和 jOOQ 自带 MockConnection，
#   钉住"发了什么 SQL、按什么参数、怎么映射回来"，不靠真库

# 集成测试 53 条（真起 Spring、真连 Testcontainers 的 mysql:8.4、真发 HTTP）
mvn -B -pl asura-database-samples -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
#   JdbcEngineIT 7 / JpaEngineIT 7 / JooqEngineIT 7  （继承 AbstractUserRepositoryIT 的 7 条）
#   R2dbcEngineIT 7 / UserApiIT 16 / ReactiveUserApiIT 9
```

**102 单元 + 53 集成全绿，行 319/319、分支 81/81、方法 122/122、类 21/21，全部 100%。**

容器是 JVM 级单例（`AbstractDatabaseIT`）：`mysql:8.4` + root + `MYSQL_ROOT_HOST=%` +
`--innodb-use-native-aio=0`，启动后统一建 `it_jdbc` / `it_jpa` / `it_jooq` / `it_r2dbc` / `it_r2dbc_api` / `it_api` 六个库。
**跑完必须销毁测试容器**（只清 Testcontainers 标签，别碰自己的库）：

```bash
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

- 三个阻塞子类**只写 `@ActiveProfiles` 与独立库名**，用例全部继承 `AbstractUserRepositoryIT`：
  种子可见、建读删、更新重写字段、重复 email 冲突、改邮箱撞车必须是 409 的业务异常、不存在 404、
  主键重复必须抛 `DuplicateKeyException` 且原行不被改动。用例只有一份，实现有四套，跑偏的那套会单独红——最后这条就是本轮抓出来的：
  JPA 用 `save()` 时它一直是绿的，因为 `save()` 把"插入主键已存在的记录"做成了静默 UPDATE。
- `R2dbcEngineIT` 用 `StepVerifier` 断言**信号序列**而不是 `block()` 后的值：
  404 必须是 `onError(ResourceNotFoundException)`，不能是先发空值再 complete——这两者在调用方是两种 bug。
- `UserApiIT` 走 `RANDOM_PORT` + 手写 `HttpApi`（`java.net.http`），断言状态码、`Location` 头、
  `ProblemDetail` 里的字段级错误、七个框架错误出口的中文文案，以及"PUT 撞唯一索引返回 409 且原记录没被改掉"。
- `ReactiveUserApiIT` 是同一组请求打到 r2dbc profile 上的对照：**同一份请求体，两个 profile 必须给同一个状态码**。
  它钉的四条是超长 400（不是 500）、浮点 400（不是静默截断）、重复 email 409、
以及"PUT 改成别人的 email 回 409 且提示带具体的邮箱值"。
- 原模块的 `contextLoads` 空壳已删除：`*Test` 不允许启 Spring（TESTING.md 第 2 节），
  启动验证由 5 个 IT 覆盖，比"上下文能起来"有意义得多。

## 8. 上生产前要补的

- **响应式事务**：`ReactiveUserService.create` 目前是"预检 + 写入"两步无事务，
  生产要用 `TransactionalOperator` 包起来，或改成数据库层的 `INSERT ... ON CONFLICT`。
- **库与账号隔离**：示例用 root + 同一个 `asura_samples`，生产要给每个应用单独账号、只授权自己的库，
  并把 `createDatabaseIfNotExist` 从连接串上去掉（建库属于运维动作，不该由应用启动时做）。
- **分页**：现在 `findAll` 返回全表。真实列表要分页，四套的分页写法完全不同
  （`JdbcClient` 手写 `LIMIT/OFFSET`、JPA 的 `Pageable`、jOOQ 的 `limit().offset()`、R2DBC 的 `Pageable` + `Page`），
  这是"同接口不同能力"最典型的一处，值得单独写一节。
- **连接池**：R2DBC 默认 `ConnectionPool`，阻塞侧用 Hikari 默认值。生产要按并发配 `initial-size`/`max-size`，
  并在 `close` 阶段确认池被正确关闭（示例里靠进程退出）。
- **并发下的版本控制**：`sys_user` 没有 `version` 列，两个请求同时 `PUT` 会互相覆盖。
  要么加乐观锁列，要么用 `UPDATE ... WHERE id = ? AND version = ?`。
- **观测**：没有接 Micrometer 的 SQL 指标，也没有慢查询日志。真项目里这比"写法优雅"重要。
