# asura-mybatis-plus-sharding-jdbc

**MyBatis-Plus + ShardingSphere JDBC 分库分表示例**。2 个物理库（`ds_0` / `ds_1`）× 2 张物理表
（`t_order_0` / `t_order_1`），分库键 `user_id`、分表键 `order_id`，主键由分片层的雪花算法生成。

这个模块要讲的不是"怎么开分片"，而是**开了分片之后 MyBatis-Plus 有哪些东西会悄悄失效或被改写**：
主键策略、`selectById` 的广播、分页的归并、全表 update 的放大、以及一个 `@Transactional` 到底管住了几个库。
每一条都在 IT 里用 SQL 日志或行数差值钉住了。

端口 `8110`，两个真实 MySQL 库（同一实例的 `asura_shard_0` / `asura_shard_1`），一个 Docker 实例即可跑起来。

## 1. 它演示了什么

| 场景 | 做法 | 实测结论 |
| --- | --- | --- |
| 写入落点 | `user_id` 定库、`order_id` 定表，全是 Inline 表达式 | `userId=1 → ds_1.t_order_0`、`2 → ds_0.t_order_1`，4 条记录正好铺满 4 张表 |
| 主键生成 | MP 用 `IdType.AUTO`，不自己造 ID | 19 位雪花 ID 由 ShardingSphere `SNOWFLAKE` keyGenerator 生成，经 generated keys 回填 |
| 带分片键查询 | `WHERE user_id = ?` | 只打一个库，SQL 不变 |
| 不带分片键查询 | `WHERE order_no = ?` | 广播成 `ds_0` 与 `ds_1` 各一条 `UNION ALL` |
| 主键查询/更新 | `WHERE order_id = ?` | **缺分库键 → 广播到两个库**，每个库里再按 `order_id` 定位到一张表 |
| 分页 | `PaginationInnerInterceptor` | `total` / `pages` 由各分片归并得出，与 `count()` 一致 |
| 全表 update | 无 where 的 `update` | 被 `BlockAttackInnerInterceptor` 拦住，不会放大成 4 个物理表 |
| 跨库写 + 异常 | `@Transactional` 里写两个库再抛异常 | LOCAL 事务下两个库都回滚，但提交阶段仍是两次独立 commit |
| 错误信封 | 404 / 405 / 406 / 415 / 分片键越界 / 金额溢出 | 全部 `application/problem+json` + 中文标题 + `type`/`instance`；`415` 不再落容器 `/error` |

## 2. 目录结构

```
org/asura/mybatisplus/sharding/jdbc
├── config/
│   ├── ShardingProperties          asura.sharding.* 配置绑定（库名 / 规则文件 / DDL / 物理库列表）
│   ├── ShardingDataSourceConfiguration
│   │       PhysicalDataSourceRegistry（建 Druid 池 + 建表）
│   │       → YamlShardingSphereDataSourceFactory.createDataSource(物理池, 规则 YAML) → @Primary DataSource
│   ├── PhysicalDataSourceRegistry  物理连接池 + 执行 db/schema.sql + 按表计数（给巡检用）
│   └── PersistenceConfig           @MapperScan + 分页/防全表更新拦截器
├── exception/                      ApiException / ResourceNotFoundException / ConflictException
├── domain/                         Order（record，自校验）、OrderStatus、PageResult、OrderRepository
├── infrastructure/persistence/
│   ├── entity/OrderEntity          @TableName("t_order") + @TableId(value = "order_id")
│   ├── mapper/OrderMapper          BaseMapper，无 XML
│   ├── converter/OrderConverter
│   └── OrderRepositoryImpl
├── service/
│   ├── OrderService                下单 / 查询 / 分页 / 取消（刻意不加 @Transactional）
│   ├── ShardInspectionService      直连物理表计数，观察分片分布
│   ├── ShardTransactionService     跨库两写 + 抛异常，演示事务边界
│   └── dto/                        CreateOrderCommand、ShardTableStat
└── web/                            OrderController + dto + ApiExceptionHandler
```

资源三个：`application.yaml`（端口与物理库）、`sharding-rules.yaml`（分片规则）、`db/schema.sql`（物理表 DDL）。

## 3. 启动与接口

先起一个 MySQL（两个库由连接串的 `createDatabaseIfNotExist` 自动创建，所以账号要有 CREATE 权限）：

```bash
docker run -d --name asura-sharding-mysql -e MYSQL_ROOT_PASSWORD=PassW0rd321 -p 3306:3306 mysql:8.4
```

```bash
mvn -B -pl asura-mybatis-plus-sharding-jdbc -am -DskipTests=true package
java -jar asura-mybatis-plus-sharding-jdbc/target/asura-mybatis-plus-sharding-jdbc-1.6.10-SNAPSHOT.jar
```

连接串与账号都可以覆盖：`DB_SHARD_0_URL`、`DB_SHARD_1_URL`、`DB_USERNAME`、`DB_PASSWORD`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/orders` | 下单，成功 `201` + `Location: /api/orders/{id}`；单号重复 `409`，校验失败 `400`（`errors` 带字段） |
| GET | `/api/orders/{id}` | 按主键查（会广播），不存在 `404` |
| GET | `/api/orders?userId=` | 带分片键查，只打一个库 |
| GET | `/api/orders/page?current=1&size=2` | 分页，`total` 由各分片归并；`size` 上限 200，超了 `400` |
| GET | `/api/orders/count` | 跨分片 count |
| GET | `/api/orders/shards` | 4 张物理表各自的行数（巡检端口） |
| POST | `/api/orders/{id}/cancel` | 取消，幂等（重复取消仍返回 `CANCELLED`） |

错误出口全是 RFC 9457 `application/problem+json`，按"调用方要改什么"分档：

| 场景 | 状态码 | `detail` 示例 |
| --- | --- | --- |
| 缺必填查询参数 | 400 | `缺少必要参数：userId` |
| 参数类型不对 | 400 | `参数 userId 的值无法解析为 Long：abc` |
| 请求体为空 / 坏 JSON / 字段类型不对 | 400 | `Unexpected character ('}' (code 125)): expected a value`（Jackson 的 `at [Source: ...]` 位置串已裁掉） |
| 请求体校验失败 | 400 | `请求参数校验失败` + `errors` 字段级提示 |
| 业务约束（`amount<=0`、`size>200`） | 400 | `size 不能超过 200，收到的是 99999` |
| 路径不存在 | 404 | `/api/nope` |
| 订单不存在 | 404 | `订单 不存在：999999` |
| 单号重复 | 409 | `订单号已存在：SO-T1` |
| 方法不对 | 405 | `该路径支持：[GET, POST]` |
| 真正没料到的运行时异常 | 500 | `服务内部错误`（原始信息只进日志） |

冒烟一轮：

```bash
curl -s -XPOST localhost:8110/api/orders -H 'Content-Type: application/json' \
  -d '{"orderNo":"A-1","userId":1,"amount":12.50}' -i
curl -s 'localhost:8110/api/orders/shards'
curl -s 'localhost:8110/api/orders/page?current=1&size=2'
```

## 4. 分片怎么接进来的

ShardingSphere **5.4 之后没有 Spring Boot Starter 了**，`shardingsphere-jdbc` 这个 jar 里只剩
`ShardingSphereDriver` 和三个工厂类。`jdbc:shardingsphere:classpath:` 这条 Driver 路径在本仓库试过，
启动就报 `SPI-00001: No implementation class load from SPI 'ShardingSphereModeConfigurationURLLoader'`，
本地任何 5.5.3 构件里都找不到该实现，所以 Driver 模式放弃。

最终走的是 Java API：

1. Spring 按 `asura.sharding.data-sources.*` 建两个 **Druid** 池（为什么必须 Druid 见第 6 节）；
2. 用 `ScriptUtils` 在物理池上把 `db/schema.sql` 跑一遍（表和索引先存在，ShardingSphere 才有元数据可读）；
3. `YamlShardingSphereDataSourceFactory.createDataSource(物理池 Map, rules 字节)` 组装出逻辑数据源，
   标 `@Primary` 交给 MyBatis-Plus。

也就是说：**物理池由 Spring 建，YAML 里只写规则**。逻辑库名也只在 `sharding-rules.yaml` 的 `databaseName` 里写，
`asura.sharding.*` 下没有第二个同名开关（曾经有过一个 `database-name`，主代码从未读它，已删）。YAML 内嵌 `dataSources` 的写法在 5.5.3 上会因为反射重建
pool properties 而 NPE，不要用。

必需依赖（BOM 里已管版本）：`shardingsphere-jdbc`、`shardingsphere-sharding-core`、
`shardingsphere-standalone-mode-core`、`shardingsphere-standalone-mode-repository-memory`、
`shardingsphere-authority-simple`、`shardingsphere-parser-sql-engine-mysql`、`com.alibaba:druid`。
少任何一个，启动或执行 SQL 时都会以 SPI-00001 的形式报出来。

## 5. 事务边界

- 单条写入落在单库单表 → 普通本地事务，`@Transactional` 正常。
- 跨库写：模块里 `ShardTransactionService` 写 `ds_1` 和 `ds_0` 各一条后抛异常，IT 断言**两个库行数都不变**。
  这说明 LOCAL 事务能把异常场景挨个回滚掉。
- 但 LOCAL 事务**不是 2PC**：提交阶段是两个库先后 commit，进程在中间没了就是部分成功。
  真要在分片层保证原子性得配 `transaction.type: XA`，代价是全链路两阶段提交。
- `asura-mybatis-plus-sharding-jdbc` 的定位是"最小可跑集成"，所以**没有**引入 Seata / XA，只在 README 与测试注释里说清楚边界。

## 6. 容易踩的坑（都是本轮实测出来的）

1. **物理池不能用 Hikari**。`StorageUnit` 构造时取
   `dataSourcePoolProperties.getConnectionPropertySynonyms().getStandardProperties().get("url")` 并直接 `.toString()`；
   Hikari 的 `jdbcUrl` 被判为非标准属性，map 里没有 `url` 键 → `NullPointerException`。
   Druid 和 `org.h2.jdbcx.JdbcDataSource` 都能被正确识别，这里统一用 Druid。
2. **分片规则里的列名必须和物理库里的真实列名同大小写**。MySQL 的列是小写，
   所以 `shardingColumn: order_id`、表达式 `t_order_${order_id % 2}`、`ds_${user_id % 2}`。
   写成 `ORDER_ID` 会报 "Inline sharding algorithms expression ... and sharding column 'order_id' do not match"；
   H2 时代反过来（必须大写），从 H2 迁过来最容易漏改。
3. **MySQL 不支持 `CREATE INDEX IF NOT EXISTS`**。`db/schema.sql` 里索引改成了建表内联的 `KEY`，
   否则第二个物理库执行建表脚本时直接语法错误。时间列用 `DATETIME(6)` 存 `Instant`，
   避免 `TIMESTAMP` 的时区换算在分片归并后被复制一次。
4. **MP 的 `@TableId` 必须显式给列名**：`@TableId(value = "order_id", type = IdType.AUTO)`。
   只写 `type = IdType.AUTO` 时 MP 生成 `SELECT id, order_no ...`，直接 `Unknown column 'id'`。
   用 `AUTO` 而不是默认 `ASSIGN_ID`，是为了让 MP 不往 INSERT 里塞自己造的雪花 ID，
   把主键生成交给分片层的 keyGenerator。
5. **DDL 必须先直连物理库执行**。ShardingSphere 建数据源时要读物理元数据，表不存在会在启动阶段就炸。
6. **`updateById` / `selectById` 会广播**：只有 `order_id`（分表键）没有 `user_id`（分库键）时，
   SQL 会同时打到 `ds_0` 和 `ds_1`，每个库里再按 `order_id` 定位到具体表。做容量评估时要算上这份放大。
7. **建表脚本写错时抛的不是 `SQLException`**。`ScriptUtils` 把执行期错误包成 `ScriptException`（RuntimeException），
   只 `catch (SQLException)` 的写法会把"哪个物理库建表失败"这条信息丢掉，启动日志里只剩一个没有上下文的异常。
   现在两种都 catch，统一翻成 `物理库 ds_N 执行建表脚本失败`。
8. **单测里不要让 Druid 去连一个死端口**。`maxWait` 默认 -1、`breakAfterAcquireFailure` 默认 false，
   `getConnection()` 会无限重试，表现是单测直接挂死（不是超时失败）。要么用 `initialSize=0` + `minIdle=0`
   让 `init()` 完全不建连接，要么像现有用例那样把驱动名写成不存在的类，让 `init()` 立刻抛。
9. **`ScriptUtils` 在 mock 的 `Statement` 上会死循环**。它靠 `getMoreResults()` / `getUpdateCount()`
   判断"还有没有结果集"，mock 的 `int` 默认返回 0（不等于 -1），不打桩就转不出来。
10. **一个 `@ExceptionHandler(Exception.class)` 会把客户端错误抬成 500**。缺 `userId`、`userId=abc`、
    `current=abc`、`PUT`、未知路径、坏 JSON 在本模块原本全是 500，调用方看到的是"服务端坏了"，只会重试。
    现在拆成六条出口（缺参数 / 类型不匹配 / 请求体不可读 / 404 / 405 / 校验失败），兜底只留
    `@ExceptionHandler(RuntimeException.class)`：Spring 的 404/405 走的是 `ServletException` 系，
    收窄到 `RuntimeException` 它们才不会被吞。
11. **`@RestControllerAdvice` 不写 `@Order` 就轮不到你**。默认 `LOWEST_PRECEDENCE`，Boot 自带的
    `ProblemDetailsExceptionHandler` 会先把这些异常接走，字段级 `errors` 一次都跑不到。加
    `@Order(Ordered.HIGHEST_PRECEDENCE)`。
12. **`NoResourceFoundException` 的构造器第三个参数才是 `resourcePath`**（`(HttpMethod, String message, String resourcePath)`），
    而且 `getResourcePath()` 回的是 `api/nope`（没有前导斜杠）。写单测时按 `(method, path, message)` 传，
    会构造出 `resourcePath=""` 的异常，测试假绿。
13. **广播分页必须限 `size`**。`/page` 没有分片键，ShardingSphere 会把 SQL 发到 4 张物理表再归并，
    `size=99999` 会让单次 HTTP 请求把四张表的行全拉进内存。上限现在放在 `OrderService.page`
    （`MAX_PAGE_SIZE = 200`），在进仓储之前就挡掉，SQL 根本不会发出去。
15. **没被 advice 接住的 4xx 会落到容器 `/error`，形状完全不受控**。改前 `POST /api/orders` 带
    `Content-Type: text/plain` 得到的不是 415 信封，而是 `{timestamp,status,error,trace:...}` 加一整条堆栈——
    本机 devtools 在 runtime classpath，它把 `server.error.include-stacktrace` 设成 `always`。
    现在补了 415 / 406 / `NoHandlerFound` 三个出口，并在 `application.yaml` 里钉死
    `server.error.include-stacktrace/include-message: never`（兜底，不是靠它输出错误）。
16. **`selectOne` 遇到重复行会抛 `TooManyResultsException`，坏数据能把接口永久搞死**。单号不是分片键，
    分片表建不了全局唯一索引；6 并发同单号实测 `201 201 409 500 201 201`，落了 4 行之后，
    **这个单号以后每次下单都是 500**。改法：`findByOrderNo` 用 `selectList(...).last("LIMIT 2")` 取第一条，
    重复数据退化成普通的"已存在（409）"。
17. **分片键越界不是服务故障**。`userId=-1` 时 ShardingSphere 报 `No sharding database route info`，
    Spring 翻成 `DataIntegrityViolationException`，原来是 500；`amount=999999999999.99` 超出
    `DECIMAL(12,2)`，MySQL 报 `Out of range value`，也是 500。两条都是调用方自己能改的输入 → 400。
    现在分两层挡：`OrderService` 校验 `userId`/`id` 为正，`Order`/`CreateOrderCommand` 校验金额上限。
18. **`ProblemDetail.forStatusAndDetail` 不给 `type`**（默认 `null`），而 `ResponseEntity` 不显式给
    `Content-Type` 时错误响应自己也要走内容协商——`Accept: application/xml` 会拿到**空 body**。
    现在所有错误响应写死 `application/problem+json`，`type` 显式 `about:blank`、`instance` 回填请求路径。
19. **分片表上的唯一键只在单个物理表内生效**。`db/schema.sql` 给 `t_order_0` / `t_order_1` 各加了
    `UNIQUE KEY uk_t_order_X_order_no (order_no)`，只把"同一张物理表内的并发重复"变成 409；
    同一单号落在 `t_order_0` 与 `t_order_1` 各一条仍然可能（`order_id` 是雪花，随机落表）。
    全局唯一要靠"以 `order_no` 为分片键的登记表"或分布式锁，README 不假装已经解决。
20. **`BlockAttackInnerInterceptor` 的异常文案**是 `Failed to process, Error SQL: UPDATE t_order`，
   外面还包了一层 `MyBatisSystemException`，断言只能匹配内层这段文字。

21. **`@NotBlank` 拦不住首尾空白，业务唯一键会被空格绕过**。`" IT-API-1 "` 与 `"IT-API-1"` 都是合法字符串，
    `uk_t_order_*_order_no` 会认为它们是两条不同的单号——同一张单被下两次，而每个物理表内的唯一索引一点没起作用。
    归一化放在 `CreateOrderCommand` 的紧凑构造器里（`orderNo = orderNo.trim()`，紧凑构造器允许给参数重新赋值）：
    它是 HTTP、测试、内部 API 唯一的必经点，归一化之后这个值对象就不存在"带空格的单号"这种形态。
    只去首尾空白，不做大小写折叠——`NO-1` 与 `no-1` 是否同一张单是业务规则，不该由 DTO 替业务决定。
    另注意：分片表的唯一键只保证"单个物理表内唯一"，跨分片的全局唯一还得靠以 `order_no` 为分片键的登记表。

22. **字段名 + 校验消息拼 detail 时，会拼出重复的字段名**。DTO 上写的是
    `@NotBlank(message = "orderNo 不能为空")`，handler 再拼 `field + " " + message`，结果是
    `"orderNo orderNo 不能为空"`——同一句话里字段名出现两次，看起来像 bug 而不是提示。
    `describe(field, message)` 在消息已经以字段名开头时装原样，否则才补前缀。
    这个坑的危险之处是它很容易被**测试固化**：`invalidBodyListsEveryFieldOnceInNameOrder` 原本断言的
    就是那句重复文案，改完代码必须先改这条断言，否则测试会告诉你"改坏了"。

23. **`user_id % 2` / `order_id % 2` 在 Java 里被抄了四遍，负数就是那第四遍的破口**。ShardingSphere 的
    `database_inline` 表达式对负数按 Java 取模算（`-1 % 2 == -1`），Java 侧手写的换算同样返回负数：改前
    `ShardInspectionService.dataSourceOf(-1L)` 会返回字符串 `"ds_-1"`——一个形状合法、实际不存在的库名，
    调用方看不出任何异常，只会拿到"该分库没有数据"。现在换算只有一份 `domain/ShardKeys`（`databaseOf` /
    `tableOf`），非正数直接 `IllegalArgumentException`，`OrderService.require`、`OrderService.listByUser`、
    `ShardInspectionService.dataSourceOf` 三处全部改为调它。**改了规则文件就得改这里**：`ShardKeysTest`
    的三条断言就是 `sharding-rules.yaml` 的镜像。

## 7. 测试

```bash
# 单元测试 133 条（不启 Spring、不碰真库）
mvn -B -pl asura-mybatis-plus-sharding-jdbc -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 34 条（Testcontainers 起 mysql:8.4，真实分片、真实 HTTP）
mvn -B -pl asura-mybatis-plus-sharding-jdbc -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
#   ShardingRoutingIT 8 / OrderApiIT 9 / ShardTransactionIT 1 / HttpEnvelopeIT 14 / ConcurrentOrderNoIT 2

# 覆盖率（行 418/418、分支 126/126、方法 144/144、类 28/28 全 100%）
mvn -B -pl asura-mybatis-plus-sharding-jdbc -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage
```

单测分布：`OrderTest` 9、`OrderStatusTest` 1、`PageResultTest` 3、`CreateOrderCommandTest` 7、
`OrderConverterTest` 3、`OrderRepositoryImplTest` 10、`OrderServiceTest` 12、`ShardInspectionServiceTest` 3、`ShardKeysTest` 3、
`ShardTransactionServiceTest` 1、`WebApiTest` 16、`ApiExceptionHandlerTest` 43、`CreateOrderRequestTest` 1、`ShardingPropertiesTest` 3、`PersistenceConfigTest` 1、
`PhysicalDataSourceRegistryTest` 12、`ShardingDataSourceConfigurationTest` 4、`AsuraShardingJdbcApplicationTest` 1。

"建池成功"与"建表成功"这两条路径过去只有 `*IT` 能走（必须有真库），现在把建池动作与建表动作都做成
`create(properties, poolFactory, schemaInitializer)` 的参数：正常启动传默认实现，单测塞 mock 池子与空实现，
于是"建表失败要把已经建好的池全关掉"这条补偿逻辑也能在单测里钉住，真连库的部分仍交给 `*IT`。

- 路由类断言一律用"前后行数差值"（`before` 快照），因为这些用例共享同一个 Spring 上下文和同一个容器库；
  单条断言绝对值会在跑第二条时失效。
- 三个 IT 各自用独立的库名（`it_route_0/1`、`it_api_0/1`、`it_tx_0/1`），互不干扰；容器是 JVM 级单例，
  由 `AbstractShardingIT` 统一启动，Docker 不可用时回落到本机 3306。
- `OrderApiIT` 用 `RANDOM_PORT` + `HttpApi` 打真实 HTTP，覆盖 201/409/400/404/分页/取消幂等/分布接口，以及 `whitespaceCannotBypassOrderNoUniqueness`（`"  IT-API-WS  "` 必须 409——去掉 trim 立刻变成 201）。
- `HttpEnvelopeIT`（14 条）是错误信封的端到端口径：真端口 + 裸 `HttpClient`，每条都断言
  `application/problem+json` + 中文标题 + `type=about:blank` + `instance` 非空 + body 里没有
  `org.springframework` / `at java.base` / `"trace"`。换成 `RestClient` 会把 406 在客户端就消化掉，测不到服务端。
- `ConcurrentOrderNoIT`（2 条）钉并发：6 并发同单号只允许 `201`/`409`，并且**重复写完之后再发一次必须是 409**
  （改前是 500——`selectOne` 撞上两行就永久报错）。它不断言"只有一条成功"，因为跨物理表的唯一性本模块给不了。

## 8. 上生产前要补的

- **分片键与容量规划**：`user_id % 2` 只是演示，生产要用一致性哈希或按时间/租户预分片，并且提前算好扩容路径。
- **分布式主键的时钟回拨**：`SNOWFLAKE` 默认依赖机器时钟，回拨会抛错或重复，要接 workerId 分配。
- **跨库查询**：本模块只用 `order_no` 做过广播，生产里 `IN` 大列表、`JOIN`、聚合都会放大成 N 倍扫描，
  要么约束查询必须带分片键，要么落宽表 / ES。
- **事务**：跨库写要按业务选 Seata AT/TCC 或本地消息表 + 对账，不要指望 LOCAL 事务。
- **分页深翻**：`LIMIT offset, size` 在分片下每片都要取 offset+size 行，深翻页需要游标或二次查询。
- **监控**：ShardingSphere 的 `sql-show` 只能用于开发，生产要接慢 SQL 与路由命中率指标。
- **单号全局唯一**：`order_no` 不是分片键，唯一索引只能约束单表。生产要么把 `order_no` 做成路由依据
  （登记表 / 号段服务），要么在网关侧用分布式锁把同一单号串起来。
- **`asura-shardingsphere` 模块**：那边是"配置大全 + 加密算法"，与本模块的"最小可跑集成"边界要写清楚，避免两份示例互相打架。