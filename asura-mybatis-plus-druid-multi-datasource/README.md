# asura-mybatis-plus-druid-multi-datasource

**固定多数据源 + 事务边界**示例。三个物理库（用户库 / 公司库 / 订单库），三个 Druid 连接池，
一个 `AbstractRoutingDataSource` 按线程上下文选库，用方法级 `@UseDataSource` 声明“这段代码跑在哪个库上”。

这个模块想讲清楚的不是“怎么配多数据源”，而是多数据源最容易出错的那件事：
**Spring 的一个事务只绑定一个连接，切库必须发生在事务开启之前**。本模块把这条规则变成了可断言的测试。

端口 `8109`，三个物理 MySQL 库。启动前需要一台 MySQL 8（同一个实例、三个库名即可）：

```bash
docker run -d --name asura-mysql -e MYSQL_ROOT_PASSWORD=PassW0rd321 \
  -p 3306:3306 mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci
```

默认连 `asura_user` / `asura_company` / `asura_order` 三个库（`createDatabaseIfNotExist=true`，首次启动自动创建），
`DB_USER_URL` / `DB_COMPANY_URL` / `DB_ORDER_URL` 可整体替换连接串。

## 1. 它演示了什么

| 场景 | 做法 | 结论 |
| --- | --- | --- |
| 单库读写 | `@UseDataSource(USER)` + 普通查询 | 切库对业务代码透明，仓储只管拿连接 |
| 单库多表事务 | `@UseDataSource(ORDER)` + `@Transactional`，订单头与订单行同库 | 一个本地事务搞定，抛异常全回滚 |
| 跨库**读** | 分别调三个库的 service，再在内存里组装 | 安全，没有一致性问题（`GET /api/orders/{id}/detail`） |
| 跨库**写** | 两个本地事务 + 失败补偿（Saga 最小形态） | 不能用一个 `@Transactional`，补偿也可能失败，生产要落消息表 |
| 事务内切库 | `@Transactional` 里 `runWith(ORDER, ...)` | **无效**，SQL 仍打在事务已绑定的那个库上，IT 断言了“表不存在” |

## 2. 目录结构

```
org/asura/mybatisplus/druid/multi/datasource
├── datasource/                 多数据源基础设施
│   ├── Database                三个库的枚举（USER / COMPANY / ORDER），同时是数据源 key
│   ├── UseDataSource           方法级注解，声明方法在哪个库执行
│   ├── DataSourceContext       当前库的 ThreadLocal 栈（push/poll/callWith/runWith）
│   ├── RoutingDataSource       AbstractRoutingDataSource，按上下文选库
│   ├── DataSourceAspect        切库切面，@Order(HIGHEST_PRECEDENCE)，比事务拦截器更外层
│   └── DataSourceInitializer   启动时逐库执行 db/*.sql
├── config/
│   ├── DataSourceConfig        三个 Druid 池 + @Primary 路由数据源
│   └── PersistenceConfig       @MapperScan + 分页/乐观锁/防全表拦截器
├── domain/                     User、Company、Order、OrderItem、OrderStatus + 仓储接口
├── infrastructure/persistence/ 按库分包的 entity / mapper / converter / RepositoryImpl
├── service/                    UserService、CompanyService、OrderService、OrderPlacementService
│   └── CrossDatabaseTxDemo     反面样例：事务内切库
├── exception/                  ApiException 及 404/409/400 子类
└── web/                        三个 Controller + web/dto + ApiExceptionHandler
```

`domain` 里全是 record，不依赖 MyBatis；`infrastructure/persistence` 才出现 `@TableName` 和 `BaseMapper`。

## 3. 启动与接口

```bash
export PATH="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
mvn -B -pl asura-mybatis-plus-druid-multi-datasource -am -DskipTests=true clean package
java -jar asura-mybatis-plus-druid-multi-datasource/target/asura-mybatis-plus-druid-multi-datasource-1.5.0-SNAPSHOT.jar
```

| 方法 | 路径 | 落在哪个库 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/users` | 用户库 | alice / bob / carol |
| GET | `/api/users/{id}` | 用户库 | |
| GET | `/api/companies` | 公司库 | C001 / C002 |
| GET | `/api/orders` | 订单库 | 含订单行 |
| GET | `/api/orders/{id}` | 订单库 | |
| GET | `/api/orders/{id}/detail` | **三个库** | 跨库读，分开查再组装 |
| POST | `/api/orders` | 用户库 + 订单库 | 跨库写，成功 201 + `Location` |
| POST | `/api/orders/{id}/cancel` | 订单库 | 乐观锁更新，重复取消幂等 |

```bash
curl -s localhost:8109/api/orders/1/detail
curl -s -X POST localhost:8109/api/orders -H 'Content-Type: application/json' -d '{
  "orderNo":"SO-1","userId":1,"companyId":1,
  "items":[{"productName":"机械键盘","quantity":1,"price":199.00}]
}'
```

## 4. 切库机制

```
Controller
   │
   ▼
UserService.findAll()          ← @UseDataSource(USER)（切面顺序 HIGHEST_PRECEDENCE）
   │  ① DataSourceContext.push(USER)
   ▼
UserRepositoryImpl.findAll()   ← 普通调用，不切库
   │
   ▼
RoutingDataSource.getConnection()  ← 读上下文，返回用户库连接
   │
   ▼
   finally: DataSourceContext.poll()
```

三个关键决定：

1. **注解标在 service 方法上，不标在 Mapper 上。** 事务拦截器的 order 是 `LOWEST_PRECEDENCE`，
   切面 order 是 `HIGHEST_PRECEDENCE`，所以执行顺序是“先切库、再开事务”，事务拿到的是目标库连接。
   如果像旧代码那样切 Mapper，事务早就把连接绑到默认库了，切了也白切。
2. **用栈而不是单值。** `OrderService.cancel()` 内部会调 `require()`（同库），
   `OrderController.detail()` 会依次调三个库；栈保证内层切完能回到外层，实测见
   `MultiDataSourceRoutingIT.nestedServiceCallRestoresOuterDatabase`。
3. **切面用反射读注解。** 见第 6 节第 1 条。

## 5. 事务边界（实测结论）

### 5.1 单库多表：正常回滚

`OrderService.create()` 上同时有 `@UseDataSource(ORDER)` 和 `@Transactional`，
订单头 + 订单行在同一个订单库事务里。单号重复时抛 `ConflictException`，两行都不落库。

### 5.2 跨库读：不需要事务

`GET /api/orders/{id}/detail` 依次查订单库、用户库、公司库。三个查询各自独立，
没有写入，也就不存在一致性窗口。

### 5.3 跨库写：一个 `@Transactional` 是假的

`CrossDatabaseTxDemo.writeUserThenOrderAndFail()` 在 `@Transactional` 里先写用户库、
再 `runWith(ORDER)` 写订单库。实测结果是：**第二条 SQL 报“表不存在”**（用户库里没有 `t_order`，异常信息里带着 `t_order`）。

第二条 SQL 根本没有打到订单库——事务已经把用户库的连接绑到线程上，
路由数据源再怎么切 key，`DataSourceUtils.getConnection()` 都返回同一条连接。
这个行为被 `OrderTransactionIT` 两条测试锁住：一条断言异常信息里有 `t_order`，
一条断言整段事务真的回滚了（`tx-rollback` 用户没有留下）。

### 5.4 跨库写的正确做法：两个本地事务 + 补偿

`OrderPlacementService.place()`：

```
校验用户（用户库）→ 校验公司（公司库）      // 只读，失败即返回，无副作用
用户下单计数 +1（用户库，独立事务提交）
  try:
    写订单 + 订单行（订单库，独立事务）      // 失败则抛
  catch:
    用户下单计数 -1（补偿）                  // 同步补偿，自己失败时挂 suppressed，不盖原异常
    rethrow
```

`OrderPlacementIT.duplicateOrderNoRollsBackUserCounter` 验证了补偿真的生效：
第二次下单先 +1 再 -1，用户计数净变化为 0。
冒烟时也能看到：`SO-SMOKE-1` 创建成功后 alice 计数=1，重复提交返回 409 且计数仍是 1。

## 6. 容易踩的坑（都是本轮实测出来的）

1. **Spring 7 下 `@annotation(useDataSource)` 参数绑定会炸。**
   advice 写成 `switchDataSource(ProceedingJoinPoint, UseDataSource)` 时，运行期抛
   `Required to bind 2 arguments, but only bound 1 (JoinPointMatch was NOT bound in invocation)`，
   哪怕编译时 `-parameters` 已开启、`argNames` 显式写上也没用。
   最终改成单形参 `(ProceedingJoinPoint)` + `MethodSignature` 反射取注解（`AnnotatedElementUtils.findMergedAnnotation`），
   顺带支持“注解在接口方法、实现在子类”的情况。
2. **`@UseDataSource` 的切面 order 必须比事务更小，但不能是 `HIGHEST_PRECEDENCE`。** 用默认 order 时
   切库会发生在事务开启之后，表现为“读默认库、写不了目标库”。但直接写 `HIGHEST_PRECEDENCE` 会抢在
   Spring 的 `ExposeInvocationInterceptor`（占 `HIGHEST_PRECEDENCE + 1`）前面，任何依赖当前
   `MethodInvocation` 的注解参数绑定都会炸——`asura-multi-datasource-transaction` 就是这么踩的。
   本模块固定 `HIGHEST_PRECEDENCE + 10`：仍然远早于事务拦截器的 `LOWEST_PRECEDENCE`，又留出了空位。
3. **`spring.sql.init` 只作用于主数据源。** 三个库要自己遍历执行建表脚本，
   否则只有默认库有表，另外两个库第一次查询就报“表不存在”。
4. **Druid 默认 `testWhileIdle=true` 但没配 `validationQuery`。** 启动会刷
   `ERROR ... testWhileIdle is true, validationQuery not set`，补 `validation-query: SELECT 1` 即可。
5. **`target/classes` 里的旧 mapper XML 会阴人。** 删掉 `src/main/resources/mapper` 后不 clean，
   旧 XML 仍会被 MyBatis 扫到，报 `ClassNotFoundException: ...artanis.dao.entity.SysUser`。
   改完 XML 目录结构一定要 `clean`。
6. **乐观锁要带版本号。** `updateById` 的实体必须 `setVersion(当前版本)`，
   否则 `OptimisticLockerInnerInterceptor` 拼不出 `where version = ?`，等于没锁。
7. **分页方言不能靠自动探测。** 多数据源下探测只会拿默认库，必须显式 `new PaginationInnerInterceptor(DbType.MYSQL)`。
8. **补偿失败不能盖掉原始异常。** `place()` 里补偿写成 `catch { compensate(); throw e; }` 时，
   补偿自己再抛（用户库连不上、行被删）就把“订单为什么没建成”换成了“补偿为什么失败”，
   调用方拿到的错误和真实原因无关。现在补偿单独 `try/catch`，异常挂到原异常的 `getSuppressed()` 上。
9. **构造器的实参在校验之前求值。** `Order.create()` 原先写 `new Order(..., totalOf(items), ...)`，
   `items = null` 时 `totalOf` 先跑，抛的是 NPE，上层永远看不到“订单至少需要一个订单行”这个原因。
   改成传 `amount = null` 让构造器自己算（它本来就会算），校验点回到构造器一处。
10. **“先查有没有”挡不住并发，唯一索引才是兜底，而且必须翻成 409。**
    `create` 的预检查只挡住先到的那一个；两个请求同时通过时，真正拦住的是 `uk_t_order_order_no`，
    抛出来的是 `DuplicateKeyException`。不翻译的话冒到 Controller 是 **500**，调用方会当服务故障重试。
    现在 catch 成 `ConflictException`（409）。

11. **自调用会让 `@UseDataSource` 静默失效。** `cancel()` 里原先写 `this.require(id)`——同一个类内部调用不过代理，
    注解根本不生效，能跑对纯粹是因为外层 `cancel()` 自己也切了库。现在把它抽成私有 `loadOrThrow()`，
    让“内层不切库”成为显式约定：谁哪天去掉外层注解，也不会以为内层还能兜住，直接看见串库报错。
12. **Saga 的补偿要区分“补偿失败”和“补偿没命中”。** 补偿调的是 `update ... where id = ?`，
    用户行在“加计数”和“补偿”之间被删掉时，SQL 成功执行、影响 0 行——`void` 签名的补偿等于把账不平当成成功。
    现在 `decrementOrderCount` 返回 `boolean`，`compensate()` 在 `false` 时打 WARN 等人工核对；
    真正的异常（用户库连不上）仍按第 8 条挂 suppressed，两种账不平分开记。

13. **`ProblemDetail.forStatusAndDetail` 不会给你中文 `title`。** 它只填 detail，title 由框架按 reason phrase
    填成 `Not Found` / `Method Not Allowed` / `Internal Server Error`，于是响应里是"标题英文、说明中文"的混排，
    前端按 title 展示就得维护两套。现在统一 `problem(status, detail)` 私有方法：title 按状态码查中文
    （400 请求参数不合法 / 404 资源不存在 / 405 请求方法不支持 / 409 资源冲突 / 415 Content-Type 不支持，
    未列举的 4xx 回落「请求失败」、5xx 回落「服务内部错误」）。路径不存在单独把 title 写成「路径不存在」，
    好在日志与监控里和业务 404 区分开。
14. **`NoResourceFoundException` / `HttpMediaTypeNotSupportedException` 不显式接就是 500。** 实测
    `GET /api/nope` 与 `POST /api/orders` 带 `text/plain` 都回 500「服务内部错误」——两者都继承
    `ServletException`，只留 `Exception` 兜底就被吞。调用方看到 500 会重试，监控会告警，实际只是 URL 或
    Content-Type 写错。补了 404/415 两条出口，405 的 detail 也改成点名方法 + 列出支持的方法。

15. **`@NotBlank` 不是"单号没有空格"。** `orderNo` 是 `uk_t_order_order_no` 的唯一键，
   而 `" SO-1 "` 和 `"SO-1"` 对 MySQL 是两个不相等的字符串——同一张单下一遍带空格就是两张单，
   用户订单数 +2、金额翻倍，唯一索引全程"正常工作"，因为它忠实地执行了一个错的判等。
   治法放在 `CreateOrderCommand` 的紧凑构造器里（`orderNo = orderNo.trim()` 再判空），
   那是所有调用方（HTTP / 测试 / 内部 API）的最后一个共同节点；只 trim 不做大小写折叠，
   `"SO-1"` 与 `"so-1"` 是否同一张单是业务规则，不能藏在 DTO 里。

## 7. 测试

```bash
# 单元测试（115 条，不连数据库）
mvn -B -pl asura-mybatis-plus-druid-multi-datasource -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试（33 条，起真实 MySQL 容器 / Spring / 真实 HTTP）
mvn -B -pl asura-mybatis-plus-druid-multi-datasource -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

单测行覆盖 **454/454 = 100%**，分支 **96/96 = 100%**，方法 **180/180**（`verify -Pcoverage`，排除 `*IT`）。

| 测试 | 条数 | 覆盖 |
| --- | --- | --- |
| `DataSourceContextTest` | 5 | 栈式进出、异常路径也恢复、空栈 poll 无害 |
| `OrderItemTest` / `OrderTest` / `UserTest` | 16 | 金额计算与归一、金额不符、空/null 订单行、取消幂等、null 与空白的字段校验（两条分支都要走） |
| `MultiDataSourceRoutingIT` | 5 | 三库各读各的、订单聚合带订单行、上下文用完即清、嵌套调用回到外层库 |
| `OrderPlacementIT` | 5 | 成功下单、单号重复触发补偿、带空格单号绕不过唯一键、用户/公司不存在时零副作用 |
| `OrderTransactionIT` | 3 | 事务内切库打到绑定连接、整段回滚、取消幂等且版本自增 |
| `OrderApiIT` | 16 | 三库读、跨库 detail、201+Location、409/400/404、取消幂等、未知路径 404、`text/plain` 415、`PUT` 405 的中文 detail |
| `DataSourceInitializerIT` | 3 | 逐库建表+种子计数、三库隔离（公司库查 `t_user` 报错）、重复执行幂等 |
| `AsuraDruidMultiDatasourceApplicationIT` | 1 | 真实 MySQL 下上下文可起、`@Primary` 是路由数据源 |

IT 基座 `AbstractMultiDataSourceIT` 用 Testcontainers 起 **三个** `mysql:8.4` 容器（`asura_it` 库），
一次跑 33 条时宿主至少要留够三台 MySQL 的余量（本机曾因另开着 24 个容器、内存吃紧导致三个库都起不来，
表现是 `Communications link failure` + `Connection refused`，拆成两次跑即全绿）；
Docker 不可用时整类跳过；每个 IT 类再通过 `asura.test.dataset=<类名>` 拿到独立 Spring 上下文，
启动时重跑建表脚本，互不污染，可以单跑也可以一起跑。

## 8. 上生产前要补的

- **补偿要能重试。** 当前是同步补偿，补偿失败只挂 `suppressed` 并打 error 日志，等于丢了。生产要落本地消息表/重试队列，并加对账任务。
- **只读查询也应显式声明库。** 现在靠 `@UseDataSource`，漏标就会落到默认库；可以把默认库设成“禁止业务写入”的库，漏标直接报错。
- **连接池按库分别调参。** 三个池的 `max-active` 要按各自 QPS 给，不能一个模板套三个库。
- **监控。** 要给每个 `DruidDataSource` 配 `filters=stat` 并注册 `StatViewServlet` 才能看到池指标，
  本示例没开（避免和 `asura-mybatis-plus-druid-dynamic-datasource` 的 `/druid` 混淆）。
- **跨库事务如果必须强一致**，就不是这个模块的解法了，要上 Seata/XA 或改成单库分表。
