# asura-mybatis-plus

MyBatis-Plus 3.5 在 Spring Boot 4 下的完整用法样例。一个能跑起来的用户/地址服务，把"插件到底怎么配、什么时候会静默失效"演示清楚：

- 分页插件（`PaginationInnerInterceptor`）+ XML 联表分页一次性取回聚合结果
- 乐观锁（`@Version`）+ 逻辑删除（`@TableLogic`）+ 自动填充（`MetaObjectHandler`）
- 防全表更新（`BlockAttackInnerInterceptor`）—— 只在缺少 WHERE 时拦，正常业务无感
- SQL 审计：`@Intercepts` 拦 `Executor.update`，把操作人、语句类型、最终 SQL 落库
- 数据落真实 MySQL 8（不再用 H2 内存库）：分页方言、乐观锁、逻辑删除、`ON DUPLICATE` 都要按 MySQL 的语义验证
- 集成测试用 Testcontainers 起 MySQL 容器，CI 与本机行为一致

## 1. 目录结构

```
src/main/java/org/asura/mybatis/plus/
├── AsuraMybatisPlusApplication.java
├── config/MybatisPlusConfig.java          # @MapperScan + 三个拦截器 + 自动填充
├── domain/                                # 零框架依赖：不 import 任何 MyBatis 类型
│   ├── User.java                          # 聚合根：注册/改资料/禁用/启用，规则都在这里
│   ├── Address.java
│   ├── UserStatus.java
│   └── repository/                        # 仓储接口（含 record 投影：UserSummary、Entry）
├── infrastructure/persistence/            # 框架相关全部收在这一层
│   ├── entity/                            # @TableName 实体，带 @Version / @TableLogic
│   ├── mapper/                            # BaseMapper 子类 + XML 对应的方法声明
│   ├── converter/                         # 实体 ↔ 领域对象
│   └── *RepositoryImpl.java               # 仓储实现，事务边界在这里
├── audit/                                 # Operator + ThreadLocal + Filter + MyBatis 拦截器
├── exception/                             # ApiException 家族 + UserNotFoundException
├── service/                               # 用例编排，跨聚合操作
│   └── dto/                               # *Command 与 PageResult：服务层出入参，不是 Web 请求体
└── web/                                   # Controller + web/dto + ApiExceptionHandler（RFC 9457）
```

`domain` 里没有 `com.baomidou` 的 import，`entity` 不往外暴露——`UserConverter` 是唯一出入口。这样换 ORM 只动 `infrastructure`。

## 2. 启动

```bash
export PATH="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
mvn -B -pl asura-mybatis-plus -am -DskipTests=true clean package
java -jar asura-mybatis-plus/target/asura-mybatis-plus-1.6.10-SNAPSHOT.jar
```

端口 **8107**（8080 是 admin 监控端，8081 已被 `asura-admin` 的 client profile 占用）。启动前需要一台 MySQL 8：

```bash
docker run -d --name asura-mysql -e MYSQL_ROOT_PASSWORD=PassW0rd321 \
  -p 3306:3306 mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci
```

默认连 `jdbc:mysql://127.0.0.1:3306/asura`（库不存在会自动建），`db/schema.sql` + `db/data.sql` 每次启动重建三张表并灌种子数据。

种子数据：`alice`（2 条地址）、`bob`（1 条地址）、`carol`（`DISABLED`，0 条地址）。

换库、换账号不用改代码，三个环境变量即可覆盖：

```bash
export DB_URL='jdbc:mysql://10.0.0.9:3306/asura?serverTimezone=Asia/Shanghai'
export DB_USERNAME=asura
export DB_PASSWORD=***          # 别写进 yaml
```

生产要把 `spring.sql.init.mode` 改成 `never`，schema 交给 Flyway/Liquibase。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/users` | 建用户，201。`username` 唯一，重复 409 |
| GET | `/api/users/{id}` | 详情，不存在 404 |
| GET | `/api/users?keyword=&status=&page=&size=` | 分页，关键字模糊匹配用户名/邮箱 |
| GET | `/api/users/summaries?keyword=&page=&size=` | XML 联表 + `GROUP BY` 统计每人地址数 |
| PUT | `/api/users/{id}` | 改年龄/邮箱，`version` 自增 |
| POST | `/api/users/{id}/disable` | 禁用，已禁用 409 |
| POST | `/api/users/{id}/enable` | 启用 |
| DELETE | `/api/users/{id}` | 逻辑删除，204；之后 `GET` 返回 404 |
| POST | `/api/users/{userId}/addresses` | 加地址，201 |
| GET | `/api/users/{userId}/addresses` | 地址列表 |
| GET | `/api/audit-logs?page=&size=` | 审计日志，按时间倒序 |

冒烟：

```bash
curl -s -X POST localhost:8107/api/users \
  -H 'Content-Type: application/json' \
  -H 'X-Operator-Id: ops-1' \
  -d '{"username":"dave","age":28,"email":"dave@example.com"}'

curl -s 'localhost:8107/api/users?keyword=dave&status=ACTIVE'
curl -s 'localhost:8107/api/users/summaries?keyword=alice'   # alice 的 addressCount 为 2
curl -s 'localhost:8107/api/audit-logs?size=10'
```

错误统一为 `application/problem+json`：`type` / `title` / `status` / `detail` / `instance`，参数校验失败额外带 `errors` 数组（每项含 `field`、`message`）。

| 场景 | 状态码 | `title` | 附加字段 |
| :--- | :--- | :--- | :--- |
| 用户不存在 / 逻辑删除后访问 | 404 | 资源不存在 | — |
| 用户名被占用、重复禁用 | 409 | 当前状态不允许该操作 | — |
| 领域规则不满足（年龄越界、邮箱格式） | 400 | 请求不合法 | — |
| 请求体字段校验（缺字段、越界、超长） | 400 | 参数校验失败 | `errors` |
| 字段值超出列宽（库层约束） | 400 | 字段值不合法 | — |
| `id` 非数字、`status` 非法枚举 | 400 | 请求参数格式错误 | `field` |
| JSON 坏掉 / 字段类型不对 | 400 | 请求体格式错误 | `field`（类型不对时） |
| 请求体带未知字段（`userAge`） | 400 | 请求体格式错误 | `field` = `userAge` |
| 路径不存在 | 404 | 接口不存在 | `detail` 带路径 |
| 方法不对 | 405 | 请求方法不支持 | 保留 `Allow`，`detail` 列可用方法 |
| `Content-Type` 不对 | 415 | 不支持的请求类型 | `detail` 列可用类型 |
| `Accept` 不对 | 406 | 不支持的响应类型 | 固定 `application/problem+json` |
| 其它数据库异常 | 500 | 服务内部错误 | 只有一句中文，不含 SQL |

框架自己抛的 4xx 走 `handleExceptionInternal` 统一翻中文——Spring 默认会把
`Method 'DELETE' is not supported.`、`No static resource api/nope.` 原样塞进 `detail`。

## 4. 分层与边界

一条写请求的完整路径：

```
UserController（@Valid 只做格式校验）
  → UserService（业务规则：唯一用户名、状态流转；@Transactional）
    → UserRepository（接口，domain 层）
      → UserRepositoryImpl（转换 + 调用 Mapper）
        → UserMapper（BaseMapper<Entity> + XML 里的 selectSummaryPage）
```

几条约定：

- **实体不进 Web 层**。`UserEntity` 带 `@TableName`、`@TableLogic`，返回给前端的是 `UserResponse`。
- **请求体、Command、实体三套类型分开**。`CreateUserRequest` 只管格式（`@NotBlank`、`@Email`），`CreateUserCommand` 是服务层契约，`UserEntity` 是存储结构。三合一之后必然出现"前端能改 `version`"这种漏洞。
- **业务规则写在领域对象里**。`User.disable()` 自己抛 `ConflictException`，服务层不重复判断状态。
- **`service` 不放接口 + impl**。单实现 + CGLIB 代理，接口只会让 `@Transactional` 的调用链更难读。

## 5. 事务与并发

- `UserService`、`AddressService` 的写方法标 `@Transactional`，读方法不开事务（MySQL 下没有实际收益）。
- 更新靠 `@Version` 乐观锁。`updateById` 返回 0 行 = 版本已被别人改掉，转 409，绝不静默成功。
- 唯一用户名靠数据库唯一索引兜底，Service 里的预检查只是为了给友好文案；两个请求同时通过预检查时，`DuplicateKeyException` 一样转 409。
- **`uk_user_username` 不带 `deleted`**：用户被逻辑删除后行还在，这个名字就一直被占着。此时预检查（查询已带 `deleted = 0`）看不见它，
  真正拦住重建的是唯一索引 → `DuplicateKeyException` → **409 而不是 500**，由 `UserCrudIT.deletedUsernameCannotBeReusedAndFailsWith409` 钉住。
  要支持"删了还能重建同名"，见第 8 节第 5 条。
- 逻辑删除由 `@TableLogic` 自动追加 `deleted = 0`。**手写 XML 必须自己带上这个条件**，插件不会改写你的 SQL 文本。

## 6. 容易踩的坑

**1. 同名不同扩展名的配置文件并存，旧的赢。**
写完 `application.yaml` 没删旧 `application.yml`，两个都打进 jar，启动报 `Cannot load driver class: com.mysql.cj.jdbc.Driver`——因为 `application.yml` 里的旧 MySQL 配置生效了。日志里看不出来源，只能 `unzip -l` 看 jar 里到底有几个 `application.*`。

**2. `getBoundSql(null)` 拿到的是半截 SQL。**
审计拦截器里想记录最终 SQL，传 `null` 得到的是 `INSERT INTO t_user ( id, created_at, updated_at )`——缺列、缺 `WHERE`。必须传 `invocation.getArgs()[1]`（真实参数对象），才能拿到 `UPDATE t_user SET username=?, age=?, ... WHERE id=? AND version=? AND deleted=0`。

**3. XML 放错目录，报 `Invalid bound statement`。**
`mapper-locations: classpath*:mapper/**/*.xml` 只认 `src/main/resources/mapper/`。文件落在 `src/main/java/...` 下时编译期无感，运行时才 `BindingException: Invalid bound statement (not found): ...selectSummaryPage`。

**4. HTTP 头里的中文会乱码——已在过滤器里还原。**
`X-Operator-Name: 测试员` 原样传进来，落库成 `æµ‹è¯•å‘˜`。根因不是本项目写错，而是 HTTP 头按规范只允许 ASCII，
Servlet 容器一律按 ISO-8859-1 解码头值：客户端塞进去的 UTF-8 字节被逐个当成 latin-1 字符，就成了那串乱码。
`HeaderText.decode()` 把它反过来做一遍——按 ISO-8859-1 取回原始字节，再用 `CodingErrorAction.REPORT`
严格按 UTF-8 解码；解不开就原样返回，所以纯 ASCII 和本来就是 latin-1 的值不会被改成问号。
`OperatorContextFilter` 里两个头都过这一层，`auditLogKeepsChineseOperatorName` 用裸 socket 发 UTF-8 头验证过
（JDK 的 `HttpClient` 会直接拒发非 ASCII 头值，集成测试只能绕开它）。
即便如此，**生产上仍不建议用请求头传中文**：这层还原只解决了自家客户端，经过任何不解码头的网关都可能再乱一次，
操作人名字应当从认证上下文取，头里只放 id。

**5. `spring.factories` 注册的配置类在 Boot 3+ 是死的。**
老代码把普通 `@Configuration` 写进 `META-INF/spring.factories` 想当自动配置用，Boot 3 起只认 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，那份文件从来没被读过。示例模块直接把配置类留在 `config` 包，由启动类扫描。

**6. 关键字只判 `null` 不判空白，会拼出 `LIKE '%   %'`。**
`UserRepositoryImpl.search` 的条件是 `keyword != null && !keyword.isBlank()`。只判 `null` 时，前端传个空格就是"查不到数据还白扫一遍全表"，
列表页看起来像坏了。这条在单元测试里直接断言 `wrapper.getSqlSegment()` 不含 `username`——真库上看不出区别。

**7. `BlockAttackInnerInterceptor` 抛的是 `MybatisPlusException` 的包装。**
直接调 Mapper 时拿到的是 `org.mybatis.spring.MyBatisSystemException`，真正原因在 rootCause。断言要写 `hasRootCauseInstanceOf(MybatisPlusException.class)`。

**8. 操作人是请求头带进来的，落库前必须按列宽截断。**
`t_audit_log.operator_id` / `operator_name` 都是 `VARCHAR(32)`，而 `X-Operator-Id` 完全由客户端决定。
33 个字符的头就会让审计 insert 撞 `Data too long`，异常按第 10 条被吞掉——**这次写操作成功，但一条痕迹都没有**，
比截断残缺严重得多。拦截器里两列都过 `truncate(value, 32)`（顺带把换行归一成空格、按代理对安全切）。
同一条思路也适用于 `sql_text`（1000）。

**9. 禁用账号还能新增收货地址。**
`User.requireActive()` 早就写在领域对象里，但没有任何用例调用它——地址用例只 `require(userId)` 判了"存在"，
没判"状态"。结果是被 disable 的用户照样能加地址。现在 `AddressService.add` 拿到聚合根后先 `requireActive()`（409），
`list` 不受限（禁用也要能看自己已有的地址）。

**10. 审计写不进去，别把业务一起拖死。**
拦截点是 `invocation.proceed()` **之后**：业务 SQL 已经执行完才轮到写 `t_audit_log`。原来这里不接异常，
审计表不存在、`sql_text` 撞列宽、字段里混进半个代理对，任何一个都会让异常继续往上抛——
事务内表现为"业务写入被整体回滚"，事务外表现为"数据已写成功但接口 500、调用方重试再写一遍"。
现在的策略是 `catch (Exception)` + `log.error` 跳过本次留痕，业务照常返回；需要"审计与业务同生共死"时，
正确做法是事务内写 outbox、事务外消费落库，而不是在拦截器里抛异常。

**11. `sql_text` 按字符数硬截断会切断代理对。**
`substring(0, 1000)` 切在 emoji 的 UTF-16 代理对中间时，落 `utf8mb4` 列报 `Incorrect string value`，
再叠加第 10 条就是"业务成功、审计失败、整笔回滚"。截断前要判 `Character.isHighSurrogate(charAt(end - 1))` 并退一格。

**12. `LIKE` 的关键字不转义，`%` 就是通配符。**
用户搜 `100%` 拼出来是 `LIKE '%100%%'`，直接退化成"匹配全表"，分页 `total` 也跟着变全表行数。
`UserRepositoryImpl.escapeLike` 先转义反斜杠再转义 `%`、`_`（MySQL 默认转义符就是 `\`，不用写 `ESCAPE`）。
转义后的值在 `#{}` 参数里，从 Wrapper 的 SQL 片段上看不到，所以这条只能直接单测那个方法。
**同一个转义必须覆盖所有搜索入口**：`/api/users?keyword=%` 原本是 0 条，`/api/users/summaries?keyword=%`
却是全表 3 条——走 XML 的那条忘了转义。两个接口对同一个关键词给出不同 `total`，前端无法解释，
`likeWildcardIsLiteralInBothSearchEndpoints` 就是钉这个的。

**13. 更新成功但回读为空，会变成 500 而不是 409。**
`save` 的更新分支是"先 `selectById` 拿版本 → `updateById` → 再 `findById` 回读"。第三次查询前如果行被物理删掉，
原来的 `orElseThrow()` 抛的是 `NoSuchElementException`，被兜底成 500，调用方分不清该重试还是该放弃。
现在两个回读点都给了明确异常：更新路径转 409（并发删除），插入路径抛 `IllegalStateException`（插入后读不回来是映射/库不一致的硬故障）。

**14. `UserStatus.valueOf(库里读到的字符串)` 的异常没有上下文。**
手工改库或迁移回滚留下 `status='FROZEN'` 时，只会得到 `No enum constant ...`，既不知道是哪一行、也不知道取到了什么，
`status` 为 `NULL` 时更是直接 NPE。`UserConverter.statusOf` 把它转成带 id 与原始取值的 `IllegalStateException`。

**15. 审计拦截器只认 `UserMapper`，`AddressMapper` 的增删改不留痕。**
`shouldAudit` 判的是 `statement.getId().startsWith(UserMapper.class.getName() + ".")`，
这是"示例只演示用户表"的刻意取舍，不是漏配。要覆盖全表，把前缀判断换成按表名白名单（`MappedStatement` 的 result maps / 实体注解）更稳妥。

**16. 长度上限只写一半，超长值会走到库里变成 500，还把 SQL 回给客户端。**
`username` 有 `@Pattern(3~32)`、`phone` 有 `@Pattern(7~15)`，但 `email`、`receiver`、`detail` 原来只有"非空/格式"，
上限只存在于 `db/schema.sql`。超一个字符，MySQL 抛 `Data too long for column 'detail'`，
当时的响应是 `500` 加**完整 Java 栈 + 整条 INSERT 语句 + Mapper 类名**：
```
{"timestamp":"...","status":500,"error":"Internal Server Error","trace":"org.springframework.dao.DataIntegrityViolationException:
 ### Error updating database. Cause: Data truncation: Data too long for column 'detail' at row 1
 ### SQL: INSERT INTO t_address ( id, user_id, receiver, phone, detail, created_at, updated_at ) VALUES (?,?,?,?,?,?,?) ..."}
```
三处一起改才算修完：① DTO 补 `@Size`，与 `schema.sql` 列宽逐字对齐（128 / 32 / 200）；
② handler 加 `DataIntegrityViolationException → 400「字段值不合法」`，SQL 只进日志；
③ `server.error.include-stacktrace: never` 兜住所有没被 handler 接住的异常。
少任何一处都会从别的入口漏出去——只补 `@Size` 的话，别处（比如批量导入）仍然能把 500 打到前端。

**17. 本机 `devtools` 在 runtime classpath，它把 `include-stacktrace` 设成 `always`。**
这个模块的 `application.yaml` 原来没写这一项，于是任何冒到 `/error` 的异常都会带上完整堆栈。
仓库里其它模块（`asura-shardingsphere`、`asura-resilience`、`asura-kafka` 等）都显式写了
`server.error.include-stacktrace: never`，这不是洁癖——不加就等于在生产上把内部结构打印给调用方。
`spring-boot-devtools` 是可选依赖、`optional=true`，但本机开发时它在 classpath 里，行为与线上不同。

## 7. 测试

```bash
mvn -B -pl asura-mybatis-plus -am test                                  # 单元测试 149 条，行 100%、分支 100%、方法 100%
mvn -B -pl asura-mybatis-plus -am verify -Pintegration                  # 集成测试 20 条，Testcontainers 起 MySQL
```

- 纯单元（149 条）：领域规则（`UserTest` 13、`AddressTest` 6、`UserStatusTest` 2）、分页元数据（`PageResultTest` 4）、
  异常族（`ApiExceptionsTest` 3）、转换器（`UserConverterTest` 5、`AddressConverterTest` 3、`UserEntityTest` 1）、
  仓储（`UserRepositoryImplTest` 17、`AddressRepositoryImplTest` 2、`AuditLogRepositoryImplTest` 2）、
  用例（`UserServiceTest` 11、`AddressServiceTest` 5、`AuditLogServiceTest` 1）、
  审计链路（`AuditLogInterceptorTest` 11、`OperatorContextTest` 3、`OperatorContextFilterTest` 6、`HeaderTextTest` 5）、
  装配（`MybatisPlusConfigTest` 4）、- Web 切片（`UserControllerTest` 14、`AddressControllerTest` 4、`AuditLogControllerTest` 2、`ApiExceptionHandlerTest` 17、`WebDtosTest` 4、`RequestSizeValidationTest` 3）、启动入口 1。
- `ApiExceptionHandlerTest` 后 10 条是这轮补的：`DataIntegrityViolationException` 只给中文且响应体不含 `INSERT`/表名、
  其它 `DataAccessException` 500 不含 SQL、404/405/415/406 四条框架出口、类型转换带 `field`、
  未知字段点名、`items[0].qty` 路径、根引用留空。
- `RequestSizeValidationTest` 直接拿 `Validator` 校 DTO：邮箱 129 字、收货人 33 字、详细地址 201 字都被拦，
  正好 128/32/200 放行——这条测试的锚点是 `db/schema.sql` 的列宽，改表就要改它。
- `web/UserCrudIT`（17）：真开端口，覆盖 201/409/400/404/204、自动填充、版本自增、逻辑删除后不可见、**逻辑删除后同名重建仍是 409（唯一索引兜底，不能变 500）**、关键字+状态分页、XML 联表的地址计数、审计日志内容与中文操作人；
  这轮新增 5 条：超长邮箱/收货人/详细地址都是 400 且响应体不含 `INSERT`/`Data too long`、两个搜索接口的 `%` 一致为 0、
  404/405/406 中文标题、`/api/users/abc` 带 `field=id`、未知字段 `userAge` 被点名。
- `infrastructure/MapperGuardIT`（3）：没有 HTTP 入口可走的安全网——无 WHERE 更新被拦、逻辑删除后行仍在但 `deleted=1`、版本号从 0 起。

两个 IT 都 `extends AbstractMySQLIntegrationTest`，由 `asura-test` 提供 JVM 级单例 MySQL 容器（镜像 `mysql:8.4`）；
容器只起一次，库名 `asura_test`，DDL 以 MySQL 为准。Docker 不可用时整类跳过，日常 `mvn test` 不受影响。

## 8. 上生产前请自查

- 删掉 `spring.sql.init`，schema 交给 Flyway/Liquibase 管理。
- 唯一索引、`deleted`、`version` 三个列必须有；逻辑删除 + 唯一索引组合要考虑"删了还能重建同名"。
  三种做法各有代价：`(username, deleted)` 联合唯一键在**有两条已删除同名行**时仍冲突，所以要把 `deleted` 改成"删除时间戳/行 id"而不是 0/1；
  或者删除时把 `username` 重写成 `原值#deleted-<id>`（要对齐审计与历史查询）；或者干脆规定"用户名永久保留"，把它写成产品规则。
  示例保留最简单的那种，并用 IT 把"重建被拒是 409 不是 500"钉住。
- `mybatis-plus.configuration.log-impl` 别在生产开 `StdOutImpl`，用日志框架的 mapper 级 DEBUG。
- 审计表会一直涨，按时间分区或定期归档，别让它拖慢主库。
- 分页 `size` 要设上限（示例在 `*RepositoryImpl` 里钳到 200，`page` 最小 1），否则 `?size=100000` 直接把库拖死。
- 操作人身份从认证上下文取，不要信任客户端传来的 `X-Operator-Id`。