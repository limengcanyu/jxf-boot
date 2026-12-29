# asura-modulith-structure

用 Spring Modulith 把一个单体拆成**边界可验证的模块**：用户、订单、库存三个业务模块 + 一个 OPEN 的 `shared` 内核。模块之间只允许两种通信方式——同步走对方暴露的 `api` 包，异步走 `shared` 里的事件——`verify()` 在单元测试里强制执行这两条规则，改坏了当场红。

演示业务的骨架是下单：校验用户（同步）→ 落 PENDING 订单并发布事件（异步）→ 库存模块扣减并回发结果事件 → 订单模块据结果改成 CONFIRMED 或 REJECTED。

端口 **8105**，`JdbcClient` + 本地真实 MySQL（库名 `asura_modulith`），不需要任何中间件以外的组件；
没有可用实例时先起一个：

```bash
docker run -d --name asura-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

## 1. 目录结构

```
org.asura.modulith.structure
├── shared                      # @ApplicationModule(type = OPEN)：事件 + 异常 + 错误格式
│   ├── event/                  #   三个跨模块事件
│   └── exception/              #   领域异常 + ApiExceptionHandler（RFC 9457）
├── user
│   ├── api/                    #   对外契约：@NamedInterface("user.api") + UserApi
│   ├── dto/                    #   RegisterUserRequest / UserView
│   └── UserAccount, UserRepository, UserService, UserController
├── order
│   ├── dto/                    #   PlaceOrderRequest / OrderView
│   └── OrderStatus, OrderRecord, OrderRepository, OrderService,
│       OrderSettlementListener, OrderController
└── inventory
    ├── dto/                    #   ProductStockView
    └── StockReservation, InventoryRepository, InventoryService,
        StockReservationListener, InventoryController
```

依赖方向（测试里逐条断言）：

```
order  ──同步──▶  user.api
order  ──事件──▶  shared.event  ◀──事件──  inventory
```

`order` 不认识 `inventory`，`inventory` 也不认识 `order`。两者的唯一交集是 `shared.event` 里的三个事件类型。

## 2. 启动

```bash
mvn -pl asura-modulith-structure -am -DskipTests=true package
java -jar asura-modulith-structure/target/asura-modulith-structure-1.6.10-SNAPSHOT.jar
```

启动后连本地 MySQL 自动建三张业务表（`db/schema.sql`）并插入种子数据（`db/data.sql`，幂等）：用户 `alice`（id=1）、商品 1「机械键盘」库存 5、商品 2「已售罄的显示器」库存 0。

事件发布注册表 `event_publication` 由 `spring-modulith-starter-jdbc` 自动建表，配置项在 `application.yaml` 的 `spring.modulith.events.jdbc.schema-initialization`。

## 3. 接口

### 用户

```bash
curl -s -X POST localhost:8105/api/users -H 'Content-Type: application/json' \
  -d '{"username":"bob","displayName":"Bob"}'
# 201 {"id":2,"username":"bob","displayName":"Bob"}
# 响应头带 Location: /api/users/2

curl -s localhost:8105/api/users/1
# 200 {"id":1,"username":"alice","displayName":"Alice"}
```

同用户名重复注册返回 **409**。

### 下单

```bash
curl -s -X POST localhost:8105/api/orders -H 'Content-Type: application/json' \
  -d '{"userId":1,"productId":1,"quantity":2}'
# 202 {"orderId":1,"userId":1,"productId":1,"quantity":2,"status":"PENDING","rejectReason":null}
```

返回 **202 而不是 201**：此刻库存还没扣，订单随时可能被拒。201 会让调用方误以为"已成功下单"。
202 同样带 `Location: /api/orders/{id}`，调用方不必从响应体里再抠一次 id。

等事件跑完再查：

```bash
curl -s localhost:8105/api/orders/1
# 200 {"orderId":1,...,"status":"CONFIRMED","rejectReason":null}

curl -s localhost:8105/api/inventory/1
# 200 {"productId":1,"name":"机械键盘","stock":3}
```

库存不够时（商品 2 库存 0）：

```bash
curl -s localhost:8105/api/orders/2
# 200 {"orderId":2,...,"status":"REJECTED",
#      "rejectReason":"库存不足：商品 2 需要 1，可用 0"}
```

商品不存在（`productId` 填个没建过的，比如 404）也一样：先 202，事件跑完变 REJECTED，
原因写"商品不存在"而不是"库存不足"——补录商品和真的缺货，客服要能一眼分开。

```bash
curl -s localhost:8105/api/orders/3
# 200 {"orderId":3,...,"status":"REJECTED",
#      "rejectReason":"商品不存在：商品 404 需要 1，可用 0"}
```

### 错误响应

统一 RFC 9457 `application/problem+json`，`title` 是给人看的中文结论：

| 场景 | 状态码 | title |
| :--- | :--- | :--- |
| 下单人不存在 | 404 | 用户不存在 |
| 商品不存在 | 404 | 商品不存在 |
| 订单不存在 | 404 | 订单不存在 |
| 用户名重复 | 409 | 用户名已存在 |
| `quantity` 为 0 / 字段缺失 | 400 | 参数校验失败（`errors` 给出字段级原因） |
| JSON 语法错 | 400 | 请求体格式错误 |
| 未知路径 | 404 | 资源不存在（`detail` 回显路径） |
| 方法不支持（如 `DELETE /api/users/1`） | 405 | 请求方法不支持 |
| `Content-Type` 不支持 | 415 | Content-Type 不支持 |
| `Accept` 只接受 `text/plain` | 406 | 无法满足 Accept |
| 路径参数不是数字（`/api/users/abc`） | 400 | 请求参数不合法（`detail` 给出参数名与原值） |

后五行走的是框架自己抛的异常（`NoResourceFoundException`、`HttpRequestMethodNotSupportedException`、
`HttpMediaTypeNotSupportedException`、`HttpMediaTypeNotAcceptableException`、
`MethodArgumentTypeMismatchException`），由 `handleExceptionInternal` 统一翻译成中文；
不覆写的话它们会原样吐出 `No static resource api/nope.` 这类英文，前端只能拿状态码猜。
406 必须显式写 `Content-Type: application/problem+json`，否则 Spring 认为"客户端不接受任何表示"而回空体。

没有 `@ExceptionHandler(Exception.class)` 兜底：它会把 404 变成 500，还会把内部异常原文回传给调用方。

## 4. 模块边界是"能测出来的"，不是文档里的约定

`ModulithArchitectureTest` 是纯单元测试，不启 Spring：

```java
ApplicationModules modules = ApplicationModules.of(AsuraModulithStructureApplication.class);
modules.verify();                                    // 边界违规 → 直接红
modules.getModuleByName("order").orElseThrow()
       .getDependencies(modules, DependencyDepth.ALL)
       .containsModuleNamed("inventory");            // 断言为 false
```

只写 `verify()` 是不够的：把 `inventory` 改成直接依赖 `order` 属于"方向不对"，但不构成违规，`verify()` 照样通过。所以测试里额外断言了四条：模块恰好四个、`shared` 是 OPEN、`order` 依赖 `user`、`order` 不依赖 `inventory`。

`order` 与 `inventory` 的循环依赖问题也是在这里暴露的：如果事件类分别放在各自的 `api` 包，`order` 要引用 `inventory.api.event`、`inventory` 要引用 `order.api.event`，`verify()` 立刻报模块环。事件放 `shared`（OPEN 模块）就是为了绕开这一点。

## 5. 事件链路：为什么下单不会"丢"

```
POST /api/orders（事务开始）
  ├─ userApi.requireExists(1)          同步：不存在立刻 404，不留垃圾订单
  ├─ INSERT orders(status=PENDING)
  └─ publish(OrderPlacedEvent)         ← 在事务内发布
事务提交 ── 注册表把事件写进 event_publication（与业务数据同一事务）
  ↓  @ApplicationModuleListener（提交后异步执行，REQUIRES_NEW 事务）
inventory.StockReservationListener
  ├─ UPDATE product SET stock = stock - :q WHERE id = :id AND stock >= :q
  └─ publish(StockReservedEvent | StockShortageEvent)
  ↓
order.OrderSettlementListener
  └─ UPDATE orders SET status = ?, reject_reason = ? WHERE id = ? AND status = 'PENDING'
```

三个细节决定了这套东西在生产上是否成立：

1. **事件必须在事务内发布**。否则注册表拿不到 `OrderPlacedEvent` 与这次提交的关联，"提交成功但事件没投出去"就会静默发生。
2. **结果事件必须在监听器自己的事务里发布**。`@ApplicationModuleListener` 自带 `REQUIRES_NEW`，所以监听器内发布的下游事件同样会被注册表记录。
3. **状态迁移用 `WHERE status = 'PENDING'` 兜底**。同一订单收到重复的 `StockReservedEvent` 时第二次 `UPDATE` 影响 0 行，状态不会从 REJECTED 被改回 CONFIRMED。日志会打出 `订单 N 不在 PENDING 状态，忽略…`。

**业务失败必须走结果事件，只有技术故障才允许留 `FAILED`**。库存不够、商品不存在、数量非法这三件事由
`InventoryService.tryReserve` 以 `StockReservation(false, available, cause)` 返回，再由
`StockShortageEvent(…, cause)` 送给订单模块，订单据此收口成 `REJECTED` 并写下原因。
把它们当异常抛出去的后果是订单永远停在 `PENDING`、`event_publication` 里躺满永远不会成功的 `FAILED` 行
（补录商品也不会让它自愈）。真正的技术故障（连不上库之类）才让异常冒泡，那条路径上 Modulith 会把事件标成
`FAILED` 等重投，**但它不会自动重投**——要么手动 republish，要么开
`republish-outstanding-events-on-restart`（重启时补投），要么自己写定时任务扫 `FAILED`。

`OrderFlowIT.missingProductRejectsOrderInsteadOfLeavingItPending` 锁的就是"商品不存在 → REJECTED + 拒绝原因 + 零 FAILED 行"。

## 6. 容易踩的坑

- **`@ApplicationModuleListener` 上不要再写 `@Transactional`**。它已带 `propagation = REQUIRES_NEW`；再叠一个默认 REQUIRED，Spring Framework 7 会在启动阶段直接拒绝：`@TransactionalEventListener method must not be annotated with @Transactional unless when declared as REQUIRES_NEW or NOT_SUPPORTED`。这是本模块第一个跑不起来的原因。
- **事件类不能放发布方的 `api` 包**。`order` ↔ `inventory` 会形成模块环，`verify()` 报 `Cycle detected`。放 `shared` 并把 `shared` 声明成 `@ApplicationModule(type = OPEN)`。
- **`shared` 会出现在每个模块的依赖里**。OPEN 模块对 `verify()` 不设限，等于自愿放弃对它的边界保护——只放事件、异常、错误格式这类"语言级"的东西，别放业务。
- **别把实体当事件载荷**。事件会被序列化进 `event_publication`（`SERIALIZED_EVENT` 是 `VARCHAR(4000)`），字段一大就写不进去；而且事件是跨模块契约，加字段等于改别人的编译依赖。本模块的事件只有 id 和几个标量。
- **`ApplicationModules.of(...)` 的种子类决定扫描根**。放错到别的包会扫出空模块列表，测试"通过"但什么也没校验。
- **返回值用 `202` + 独立查询**。想在 `POST` 响应里直接给出 CONFIRMED 就得同步等事件，等于把异步链路又拽回同步。
- **"先 count 再 insert"挡不住并发重名**。`UserService.register` 先 `countByUsername` 再插，两个并发请求会同时查到 0，最后靠 `app_user.username` 的唯一索引只放一个过——不接 `DuplicateKeyException` 的话第二个请求就是 500，而它应该是 409。`UserRepositoryIT` 里那条"同名第二次插入必抛"是这个 catch 成立的前提。
- **数量为负会把库存加上去**。`decrease` 的条件是 `stock >= :quantity`，负数时恒成立，`stock = stock - (-5)` 反而让库存变多。服务层先挡住 `quantity < 1`（返回"数量非法"，省一次注定 0 行的 UPDATE），SQL 里再补 `:quantity > 0` 兜底；`InventoryRepositoryIT` 用真库锁这条。
- **"业务失败" 被写成异常，订单就永远挂住**。这是本模块改过的一处真缺陷：`tryReserve` 原来在商品不存在时抛 `ProductNotFoundException`，监听器 rethrow，事件变 `FAILED`——而 `FAILED` 不会自动重投，"商品不存在"补数据也救不回来，订单永远 `PENDING`，还会污染同类其它用例对 `EVENT_PUBLICATION` 的断言。正解是把原因放进结果对象（`StockReservation.cause`）随事件传出去。
- **`StockShortageEvent` 加字段 = 改别人的编译依赖**。它住在 OPEN 的 `shared` 里、被两个模块同时引用。这次加 `cause` 之所以安全，是因为消费方对新字段做了 `null`/空白回落（回落成"库存不足"），历史 `FAILED` 事件重投时不会写出 `null：商品 …`。
- **"事件在 `event_publication` 里"不等于"会自动重投"**。见上一节，失败事件只是被标 `FAILED` 躺着，补数据不会让它自己跑起来。

## 7. 测试

```bash
# 单元测试 80 条（不连库、不启完整上下文），行覆盖 248/248 = 100%、分支 56/56 = 100%、方法 81/81
mvn -B -pl asura-modulith-structure -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 15 条（Testcontainers 起真实 MySQL 8.4），IT 归 failsafe，必须在 integration profile 下 verify
mvn -B -pl asura-modulith-structure -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=false verify -Pcoverage,integration

# 跑完清测试容器（只清 Testcontainers 标签，不动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

- 单元 `ModulithArchitectureTest`（5）：`verify()`、模块清单恰好四个、`shared` 为 OPEN、`order` 依赖 `user` 且不依赖 `inventory`、`inventory` 不依赖 `order`。不启 Spring。
- 单元 `OrderRepositoryTest` / `UserRepositoryTest` / `InventoryRepositoryTest`：钉 SQL 的参数绑定、主键回填、列映射顺序，以及"计数为 null 不能当 1"这类异常数据下的坑。
- 单元 `StockReservationListenerTest`（3）：扣减成功回"已锁定"、不足回"未锁定 + 原因"、商品不存在同样回"未锁定"（订单才能收口成 REJECTED，而不是挂在 PENDING）。
- 单元 `OrderSettlementListenerTest`（6）：确认与拒绝两条路径互不串台、重复投递影响 0 行静默忽略、拒绝原因照抄库存模块给的 cause、cause 为 `null`/空白时回落成"库存不足"。
- 单元 `ModulithWebApiTest`（12）：201 带 `Location`、404/409、字段校验 400 带 `errors`、坏 JSON 400 有专门文案、路径参数非数字 400、方法不支持 405、未知路径 404、`Content-Type` 不支持 415——都不是 500，且文案是中文。
- 集成 `OrderFlowIT`（4）：202 → CONFIRMED、库存真的减 2、注册表清空；下单人不存在 404 且不留订单；`quantity=0` 400；商品不存在 → REJECTED 且原因写"商品不存在"、注册表里零 `FAILED` 行。
- 集成 `OrderRejectedIT`（2）：库存 0 被拒绝且给出可读原因；超量下单不把库存扣成负数。
- 集成 `InventoryRepositoryIT`（4）/ `UserRepositoryIT`（5）：仓储 SQL 在真库上的行为——`stock >= :quantity`
  条件真的挡住超扣、数量为 0/负数时库存不被反向加回、自增主键真的能取回、同名插入真的被唯一键挡住、查不到时返回空 Optional。

集成测试都用 `Wait.until` 轮询数据库等事件落地，**没有 `Thread.sleep`**。所有 IT 共用一个 Testcontainers 实例，
商品/用户名一律带随机后缀现场造，写死 1 号商品或 `alice` 会和别的用例撞。

## 8. 上生产前请自查

- `event_publication` 会随业务量增长。`completion-mode: delete` 已配置为投递成功即删除；需要审计轨迹时改 `keep` 并配归档任务，别让它无限涨。
- 失败事件只应该由**技术**故障产生。业务失败（缺货、商品不存在、数量非法）已经在库存侧收口成结果事件，不会走到这条路上；剩下的 `FAILED` 才是要告警的，生产建议接 `spring.modulith.events.republish-outstanding-events-on-restart=true`，或写一个定时任务扫 `status = 'FAILED'` 并告警——`FAILED` 行数应该是 0，非 0 就是真有故障。
- 事件表 DDL 目前靠 `spring.modulith.events.jdbc.schema-initialization` 启动时建。生产要关掉它，改由 Flyway/Liquibase 管；
  另外注意 Modulith 建的是大写表名 `EVENT_PUBLICATION`，Linux 上的 MySQL 表名大小写敏感，手写 SQL 时别写小写。
- 监听器线程池是 Modulith 默认的。下单量大时要显式配 `TaskExecutor` 的队列容量，否则高峰会把事件堆在内存队列里。
- 跨模块只走 `api` 接口和事件，不要让 `order` 去 join `product` 表——那是最容易悄悄长出来的隐性耦合。