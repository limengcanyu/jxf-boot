# asura-shardingsphere

**ShardingSphere 5.5.3 JDBC 的五套规则示例**：一套代码 + 五个 profile，分别演示只分表、只分库、
分库又分表、读写分离、字段加密。

这个模块要讲的不是"分片怎么写 YAML"，而是 **5.4 之后 ShardingSphere 不再提供 Spring Boot Starter
之后该怎么接**：物理连接池归 Spring 管、规则归 ShardingSphere 的 YAML 管、两边用
`YamlShardingSphereDataSourceFactory` 拼起来；以及 5.5.3 的规则字段名和网上大量 5.0~5.3 的教程
**已经不一样了**，直接抄配置会在启动时炸在 "Cannot create property=xxx" 上。

端口 `8111`，物理库是真实 MySQL 8.4（本机 Docker），每个规格一套 database，启动前要先有库。

## 1. 它演示了什么

| 规格 | 物理布局 | 实测结论 |
| --- | --- | --- |
| `sharding-tables` | 1 库 × 2 表，`order_id` 定表 | 4 单 → `t_order_0=2` / `t_order_1=2` |
| `sharding-databases` | 2 库，`user_id` 定库 | 4 单 → `ds_0.t_order=2` / `ds_1.t_order=2`；广播表 `t_address` 两库各 1 条 |
| `sharding-databases-tables` | 2 库 × 2 表，`user_id` 定库、`order_id` 定表 | 4 单铺满 2 库 × 2 表（每格 1 条） |
| `readwrite-splitting` | 1 库两池：`ds_write` / `ds_read` | 写走 write 池、读走 read 池；把 read 池换成空库后查询立刻查不到，证明路由真的生效 |
| `encrypt` | 1 库，`mobile` 逻辑列 → `mobile_cipher` 密文列 | 库内存 `HXqZ08n4dx5s4a+sBKNLKQ==`；`WHERE mobile = ?` 改写后仍能命中 |

配套要讲的四件事，都在 IT 里钉住了：

- **主键由谁生成**：`!BROADCAST` / `!SINGLE` 没有 keyGenerator，所以四张表统一用 MyBatis-Plus 的
  `IdType.ASSIGN_ID`。雪花由分片层生成的写法在 `asura-mybatis-plus-sharding-jdbc` 里演示。
- **不分片的表怎么办**：用 `!SINGLE tables: "*.*"` 兜底，否则执行时报 `TableNotFoundException`。
- **广播表怎么写**：独立规则 `!BROADCAST`（不是 `!SHARDING` 的一个字段），写一份、每个物理库各落一条。
- **逻辑库名可配置**：`asura.sharding.database-name` 会覆盖规则文件里的 `databaseName`，同一 JVM 里
  跑多个上下文不会撞同名逻辑库（集成测试就是这么隔离的）。

## 2. 目录结构

```
org/asura/shardingsphere
├── AsuraShardingSphereApplication
├── config/
│   ├── ShardingProperties            asura.sharding.* 绑定（库名 / 规格名 / 规则文件 / DDL / 物理库）
│   ├── ShardingDataSourceConfiguration  物理池 → 规则 YAML → 逻辑数据源
│   ├── PersistenceConfig             MapperScan + 分页插件 + 全表更新拦截
│   └── PhysicalDataSourceRegistry    Druid 池、执行 DDL、按库统计物理表行数
├── exception/                        ApiException / ResourceNotFoundException / ConflictException
├── domain/
│   ├── Order / OrderItem / Address / Customer / OrderStatus / PageResult
│   └── repository/                   四个仓储接口
├── infrastructure/persistence/
│   ├── entity/ mapper/ converter/    四套 Entity / Mapper / Converter
│   └── *RepositoryImpl               仓储实现（MyBatis-Plus，无 XML）
├── service/
│   ├── OrderService / AddressService / CustomerService / ShardInfoService
│   └── dto/                          CreateOrderCommand / CreateAddressCommand / CreateCustomerCommand
└── web/
    ├── OrderController / AddressController / CustomerController / ShardController
    ├── ApiExceptionHandler           ProblemDetail
    └── dto/                          Request / Response / PageResponse / ShardInfoResponse
```

规则与建表脚本按规格分目录，跟着 profile 走：

```
resources/
├── application.yaml                  端口 8111、默认 profile、逻辑库名
├── application-{五套规格}.yaml        每套自带物理库（MySQL 连接串）与 rule-set
└── sharding/<规格>/rules.yaml         规则
    sharding/<规格>/schema.sql         建表（分库规格用 schema-ds_0.sql / schema-ds_1.sql）
```

`schema-<dsName>.sql` 优先于 `schema.sql`：分库规格里两库的建表语句可以不同（比如只有某一库有广播表）。

## 3. 五套规格怎么切换

```bash
# 换 profile 就换规格，代码一行不动
java -jar asura-shardingsphere.jar --spring.profiles.active=sharding-databases
```

`application.yaml` 里 `spring.profiles.active` 默认 `sharding-tables`。每个 profile 只声明两件事：

```yaml
asura:
  sharding:
    rule-set: sharding-databases          # 决定默认读 sharding/sharding-databases/rules.yaml
    data-sources:                          # 物理库，key 必须与 rules.yaml 里的引用一致
      ds_0:
        url: jdbc:mysql://127.0.0.1:3306/asura_ss_dbs_0?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
        username: root
        password: PassW0rd321
```

规则文件与建表脚本的路径由 `rule-set` 推导，也可以显式写 `asura.sharding.rules` / `schema` 覆盖。
连接串带 `createDatabaseIfNotExist=true`，账号要有 `CREATE` 权限（本地 root 即可），首次启动自动建库。

本地起库（不建库也行，连接串会自己建，但要有实例）：

```bash
docker run -d --name asura-mysql -p 3306:3306 \
  -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

## 4. 启动与接口

```bash
mvn -B -pl asura-shardingsphere -am -DskipTests=true package
java -jar asura-shardingsphere/target/asura-shardingsphere-1.6.11-SNAPSHOT.jar \
     --spring.profiles.active=sharding-tables
```

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/orders` | 下单，`Location` 指回详情 |
| GET | `/api/orders/{id}` | 按主键查（分表规格下直接命中单张物理表） |
| GET | `/api/orders?userId=` | 按用户查（分库规格下命中单库） |
| GET | `/api/orders/page?current=&size=` | 分页，`total` 由各分片归并；`size` 上限 200，超了 `400` |
| GET | `/api/orders/count` | 总行数（跨全部物理表） |
| POST | `/api/orders/{id}/cancel` | 取消，幂等；已支付拒绝 |
| DELETE | `/api/orders/{id}` | 删除，`204` |
| POST / GET | `/api/addresses` | 广播表：写一份，每个库各一条 |
| POST | `/api/customers` | 客户，加密规格下手机号以密文落库 |
| GET | `/api/customers?mobile=` | 按手机号查，加密规格下改写为密文等值查询 |
| GET | `/api/shards/info` | 当前规格、物理库列表、每张物理表的行数 |

错误出口统一是 RFC 9457 `application/problem+json`，按"调用方要改什么"分档：

| 场景 | 状态码 | `detail` 示例 |
| --- | --- | --- |
| 缺必填查询参数 | 400 | `缺少必要参数：userId` |
| 参数类型不对（`?userId=abc`、`/orders/abc`） | 400 | `userId 参数格式不对` |
| 请求体坏 JSON / 空 body | 400 | `Unexpected character ('}' (code 125)): expected a value`（Jackson 的 `at [Source: ...]` 已裁掉） |
| 校验失败 | 400 | `请求参数校验失败` + `errors` 字段级提示 |
| 业务约束（`size>200`、页码非正） | 400 | `size 不能超过 200，收到的是 99999` |
| 订单/客户不存在 | 404 | `订单不存在：999999` |
| 路径不存在 | 404 | `/api/nope` |
| 单号重复 | 409 | `订单号已存在：SO-S2` |
| 方法不对 | 405 | `该路径支持：[GET, POST]` |
| 真正没料到的运行时异常 | 500 | `服务内部错误`（原始信息只进日志） |

`/api/shards/info` 是这个模块的"照妖镜"：每张物理表的行数直接查 `DatabaseMetaData` + `COUNT(*)`，
表名不预设，换规格不用改代码。

## 5. 规则是怎么接进来的

5.4 之后没有 starter，装配只有三步（`ShardingDataSourceConfiguration`）：

1. `PhysicalDataSourceRegistry` 用 Druid 建好每个物理库的池，跑一遍 DDL；
2. 读 classpath 上的规则 YAML，把里面的 `databaseName` 换成配置值；
3. `YamlShardingSphereDataSourceFactory.createDataSource(物理池 Map, 规则字节)` 得到逻辑 `DataSource`，
   标 `@Primary` 给 MyBatis-Plus 用。

规则 YAML 里**只写规则不写 dataSources**：5.5 若把 `dataSources` 写进规则，它会用反射重建池属性，
Hikari 的 `jdbcUrl` 直接让 `StorageUnit` NPE。

## 6. 容易踩的坑（全部是本轮实测出来的）

1. **5.0~5.3 的 `spring.shardingsphere.*` 扁平配置在 5.5.3 下完全不生效**。新格式是
   `databaseName:` + `rules: - !SHARDING`，YAML 标签式规则。原模块那 7 套旧配置就是这么静默失效的。
2. **`!SHARDING` 没有 `broadcastTables` 字段**。写它会 `Cannot create property=broadcastTables`；
   广播表是独立规则 `!BROADCAST`，需要 `shardingsphere-broadcast-core`。
3. **没在规则里出现的表会 `TableNotFoundException`**，必须交给 `!SINGLE tables: "*.*"`，
   需要 `shardingsphere-single-core`。
4. **`!READWRITE_SPLITTING` 的字段叫 `dataSourceGroups`**，写成 `dataSources` 报
   `Cannot create property=dataSources`。
5. **AES 加密必须给 `digest-algorithm-name`**（如 `MD5`），只给 `aes-key-value` 报
   `digest-algorithm-name can not be null or empty`；key 必须 16 / 24 / 32 字节。
6. **`!BROADCAST` / `!SINGLE` 都没有 keyGenerator**。主键只能应用侧生成，所以这里的 Entity 统一
   `IdType.ASSIGN_ID`；照抄 `IdType.AUTO` 会得到 `NULL not allowed for column "ORDER_ID"`。
7. **列名大小写跟物理库走**。MySQL 的列是小写，`shardingColumn` 与 Inline 表达式就必须写
   `order_id` / `user_id`；照抄 H2 时代的大写会报
   "Inline sharding algorithms expression ... and sharding column 'order_id' do not match"。
8. **元数据查表要同时传 catalog 和 schema**。MySQL 把"库"放在 catalog、`getSchema()` 返回 null，
   只传 schema 会跨到同实例的其他库，别的规格建的表就漏进来了（`/api/shards/info` 会去数一张
   本库不存在的表）。`PhysicalDataSourceRegistry.listTables` 两个都传。
9. **SQL 里标识符用反引号**。MySQL 默认不开 `ANSI_QUOTES`，`SELECT "mobile"` 是字符串常量，
   不是列名——`EncryptColumnIT` 原来用双引号查密文列，MySQL 上直接"查得到"一行假数据。
10. **分片键落在物理表范围外会打到不存在的表**：`WHERE order_id = -1` 会算成 `t_order_-1`，
    报 `TableNotFoundException` 而不是"记录不存在"。查不存在的记录请用**范围内的 id**。
11. **雪花 ID 的末位不可控**：MyBatis-Plus 的 sequence 带抖动，同一毫秒内连续 4 条可能全落一张表
    （实测出现过 0:4）。拿它断言"两张表都被写满"会随机红；要断言分布就用可控的分片键（`user_id`）。
12. **只 `catch (SQLException)` 接不住写错的 DDL**。`ScriptUtils.executeSqlScript` 在脚本里的 SQL 报错时抛的是
    `ScriptException`（RuntimeException），不是 `SQLException`——异常会绕过 `initSchema` 直接冒到启动流程，
    日志里只剩一句"语法错"，看不出是哪个库、哪个脚本。现在同时接 `ScriptException` 并在消息里带上库名与脚本路径。
13. **`schema.sql` 换成 `schema-<ds>.sql` 不能用 `String.replace`**。`replace(".sql", ...)` 会把路径里**所有**
    `.sql` 都换掉，目录名恰好含 `.sql` 时会得到一个不存在的路径；而"脚本不存在"是会静默回退到共享脚本的，
    症状是分库规格下两个库都建了全套表（`/api/shards/info` 里冒出一张本库不该有的表）。现在只替换结尾那一段。
14. **表名拼进 SQL 的地方要留白名单**。`SELECT COUNT(*) FROM ` + table 里的标识符没有占位符可用，
    `PhysicalDataSourceRegistry.countRows` 是 public 的，不能假设调用方只会传元数据里的表名，
    入口用 `^[A-Za-z0-9_]{1,64}$` 挡住半句 SQL。
15. **`DruidDataSource#getConnection()` 的返回类型是 `DruidPooledConnection`**。单测里用 `java.sql.Connection` 打桩
    直接编译不过（协变返回类型），得用 `DruidPooledConnection`。另外 `initialSize=0` 时 Druid 只校验参数不建连接，
    所以"建池参数是否正确"这条单测不需要真库。
16. **`target/classes` 里的旧 `logback.xml` 不清 `target` 仍会被打进 jar**。原模块的 `logback.xml` 依赖
    SkyWalking 的 `GRPCLogClientAppender`，删依赖不删文件，启动就 `ClassNotFoundException`。
17. **`serverTimezone=UTC` 会让写入的时间读回来变成 8 小时后**。库里的 `created_at` 是 `DATETIME(6)`，
    存的就是本地时间；连接串声明"服务器在 UTC"之后，写进去原样不动、读出来按 UTC→本地转换，
    刚下的单返回 `10:43`、再查一次变 `18:43`，排序和对账把这单当成"未来的订单"。单个单测和 100% 覆盖率
    都抓不到，因为两侧断言只比较自己构造的值。现在五个 profile 与 IT 基类统一用
    `connectionTimeZone=LOCAL`（不转换，跟 JVM 时区走），并有一条 IT 断言"写入与读回逐字相同"。
18. **自定义加密算法用"年月日"做平移是不可逆的**。`minusYears(30).plusMonths(5).plusDays(21)` 与
    `plusYears(30).minusMonths(5).minusDays(21)` 不是互逆的一对：`minusMonths` 在月末截断，
    31 日减 5 个月落到 30 日，加回来换不回 31 日。抽样 3000 个日期有 511 个往返差一天
    （2020-01-29 落库、读出来 2020-01-30）。现在 `DateEncryptAlgorithm` 改成固定天数平移
    （`minusDays(10785)` / `plusDays(10785)`），加减严格互逆。
19. **加密算法里用 `int` 算乘法会在千万级明文上溢出**。`明文 * 25 + 2022` 写到一亿时溢出成负数
    （`-1,794,965,274`），密文落库看着有值、读出来是另一条业务数据。现在全程 `long` 并配
    `Math.multiplyExact`；解密侧也不再"见数就除"——密文不满足 `(密文 - 2022) % 25 == 0`
    说明不是本算法产出的值，抛错比静默返回一个错数安全。
20. **`schema.sql` 开头是 `DROP TABLE IF EXISTS`**：每次启动都会把六张表重建，之前的演示数据会被清掉。
    这是示例模块图省事，接生产库前必须把 DDL 换成 Flyway / Liquibase 的版本化迁移。

21. **`@ExceptionHandler(Exception.class)` 会把客户端错误洗成 500**。缺 `userId`、`PUT /api/orders`、
    未知路径、坏 JSON 在本模块原本全是 500（`{"detail":"服务内部错误"}`），调用方从状态码上看不出"改请求就能成"。
    现在拆成六条出口（缺参数 / 类型不匹配 / 请求体不可读 / 404 / 405 / 校验失败），兜底只留
    `@ExceptionHandler(RuntimeException.class)`——Spring 的 404/405 是 `ServletException` 系，
    收窄到 `RuntimeException` 才不会被吞。同时补 `@Order(Ordered.HIGHEST_PRECEDENCE)`：不写时默认
    `LOWEST_PRECEDENCE`，Boot 的 `ProblemDetailsExceptionHandler` 会先接走，字段级 `errors` 一条都跑不到。
22. **`NoResourceFoundException` 的第三个构造参数才是 `resourcePath`**（`(HttpMethod, String message, String resourcePath)`），
    且 `getResourcePath()` 回的是 `api/nope`（没有前导斜杠），要自己补。按 `(method, path, message)` 传会构造出
    `resourcePath=""` 的异常，单测假绿，真端口复测才发现。
23. **广播分页必须限 `size`**。`/api/orders/page` 没有分片键，SQL 会被打到所有物理表再归并，
    `size=99999` 就是"一次 HTTP 把全部行拉进内存"。上限（`MAX_PAGE_SIZE = 200`）放在 `OrderService.page`，
    在进仓储之前挡掉，SQL 根本不会发出去。

15. **没被 advice 接住的 4xx 会落到容器 `/error`**。`POST /api/orders` 带 `Content-Type: text/plain`
    改前不是 415 信封，而是 `{timestamp,status,error,trace:...}` 加一整条堆栈（devtools 把
    `include-stacktrace` 设成 `always`）。现在补了 415 / 406 / `NoHandlerFound` 三个出口，
    并在 `application.yaml` 钉死 `server.error.include-stacktrace/include-message: never`。
16. **分片规则会把"调用方传错"变成数据库异常**。分库 profile 下 `userId=-1` 被拼成 `ds_-1`，
    ShardingSphere 报 `No sharding database route info`，Spring 翻成 `DataIntegrityViolationException` → 500；
    `amount` 超 `DECIMAL(12,2)` 则报 `Out of range value` → 500。两条都是调用方自己能改的输入 → 400。
    现在分两层挡：`OrderService` 校验 `userId`/`id` 为正，`Order`/`CreateOrderCommand` 校验金额上限。
17. **`ProblemDetail.forStatusAndDetail` 不给 `type`**，而直接返回 `ProblemDetail`（不写死 Content-Type）
    时错误响应自己也要走内容协商：`Accept: application/xml` 拿到 406 + 空 body。现在出口统一
    `ResponseEntity<ProblemDetail>` + `application/problem+json`，`type` 显式 `about:blank`、`instance` 回填路径。
18. **状态机冲突要抛业务异常，不要抛 `IllegalStateException`**。`Order.cancel()` 对已支付订单原来抛
    `IllegalStateException`，被 500 兜底成"服务内部错误"；现在抛 `ConflictException`（409）。
    反过来说，**不要给 `IllegalStateException` 配全局 409 处理器**——框架自己抛的 `IllegalStateException`
    会被误判成"状态冲突"，真 bug 就看不见了。
19. **“这次读的结果要决定能不能写”的读，必须读主库**。`place` 里的单号唯一性预检是普通的 `SELECT`，
    读写分离规格下它被路由到副本；副本延迟期间看不到主库刚提交的那一单，预检说“单号可用”，
    紧接着就多出一条同号订单——而 `t_order` 上没有 `order_no` 唯一键（分片规格下它也只能保证单表内唯一），
    这条读就是唯一的闸。现在用 `PrimaryReadHint`（`HintManager.setWriteRouteOnly()`）把这次读钉在主库。
    **`HintManager` 是线程级的，必须 try-with-resources**：漏了 `close()`，Tomcat 复用的那个线程之后所有
    查询都会继续打主库，读库白搭。`ReadWriteSplittingRoutingIT#duplicateOrderNoIsRejectedEvenWhenTheReplicaIsEmpty`
    （副本换成空库）是它的守门用例。
20. **写完再回读一次，在读写分离下就是“读到旧值”**。`cancel` 原来是 `require(id).cancel()` → `updateStatus`
    → `require(id)`，第二次读落到副本，延迟期间读回来还是 `CREATED`：客户端看到“取消没生效”会一直重试，
    UI 永远不变成已取消。状态就是刚写下去的那个值，直接返回内存里的对象即可（顺带省一次查询）。
    这类“写后回读”的断言要盯住**读了几次**（`verify(repository, times(1))`），否则回读消失或回来都不会被发现。


## 7. 测试

```bash
# 单元测试 203 条（不启 Spring、不连库）
#   领域/异常/转换器/仓储/服务/三个控制器 + ShardController / 配置 / 两个加密算法 / main
mvn -B -pl asura-shardingsphere -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 45 条（起 Spring、真实分片、Testcontainers 的 mysql:8.4、真实 HTTP）
#   ShardingTableRoutingIT 7 / ShardingDatabaseRoutingIT 4 / ShardingDatabaseTableRoutingIT 2
#   ReadWriteSplittingIT 3 / ReadWriteSplittingRoutingIT 2 / EncryptColumnIT 3 / OrderApiIT 8
#   HttpEnvelopeIT 16
mvn -B -pl asura-shardingsphere -am verify -Pintegration
```

单测行覆盖 **641/641 = 100%**，方法 **249/249 = 100%**，类 **52/52**，分支 **198/208**（`verify -Pcoverage`，排除 `*IT`）。
`WebApiTest` 覆盖"客户端错误不许 500"（缺 `userId`、坏 JSON、`PUT`、类型错），`ApiExceptionHandlerTest` 28 条
逐条钉住各出口（分片路由失败/分片表路由失败/数值越界、415/406、绑定结果无字段错误、兜底不泄露消息）；
`HttpEnvelopeIT` 16 条是信封的端到端口径（真端口 + 裸 `HttpClient`，`Accept: xml` 打成功路径得 406 信封、
打错误路径仍得错误信封）；
`OrderServiceTest` 加两条分页上限用例（超限在进仓储之前就 400，边界 200 放行），以及三条“取消不许回读”（`findById` 只许调一次）。
两处需要"不连库也能测"的地方靠注入：`PhysicalDataSourceRegistry.create(properties, poolFactory)` 让单测塞 mock 池，
`ShardingDataSourceConfiguration.dataSource` 用 `mockStatic(YamlShardingSphereDataSourceFactory)` 断言规则里的
`databaseName` 确实被配置值替换。

同一个 JVM 里跑 8 个集成测试类，会起 8 个 Spring 上下文，各自用不同的 `database-name` 与不同的 MySQL 库名，
互不干扰。行数断言一律用"前后差值"，因为它们共享同一个容器实例。

容器是 JVM 级单例（`AbstractShardingSphereIT`）：`mysql:8.4` + root + `MYSQL_ROOT_HOST=%`
（`createDatabaseIfNotExist` 要建库权限）+ `--innodb-use-native-aio=0`（macOS 上多容器并发会抢 AIO 槽）。
**跑完必须销毁测试容器**，只清 Testcontainers 打的标签，别碰自己的库：

```bash
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

`ReadWriteSplittingRoutingIT` 单独把 read 池指向一个**空库**：写入正常、查询查不到，才真正证明
"读被路由到了副本"，否则"读写都打主库"也能让"写完读得到"通过。

## 8. 上生产前要补的

- **规则用动态配置**：这里规则是打包进 jar 的 YAML，改规则要重启。生产接 ZooKeeper / Nacos 的
  `mode.repository`，至少把 `Standalone` 换掉。
- **`!SINGLE` 通配改成显式列表**：`*.*` 省事，但线上每加一张表都要重新确认路由，不如列出来。
- **分布式事务**：跨库写仍是两次独立提交，需要 BASE 事务（Seata）或按 `user_id` 把相关表绑到同一个库。
- **读写分离要处理延迟**：这里两个池指向同一个 MySQL 库，所以"写完立刻读得到"；真实主从需要
  强制走主库的开关（刚写完的请求读主库）。
- **加密的密钥管理**：`aes-key-value` 写死在 YAML 里只能用于演示，生产必须进 KMS / 配置中心，
  并且要规划密钥轮换（换 key 需要重刷存量密文）。
- **`/api/shards/info` 要关掉**：它把物理库名和每张表的行数直接吐出来，线上是信息泄露面。