# asura-statemachine

Spring StateMachine 4 的订单状态机示例：一个订单从创建到完成/取消/退款的流转，全部由状态机驱动，
业务代码里不写任何 `if (status == ...)` 判断。

- 端口：**8099**
- 任务：`OrderStateMachineService`
- 转移表：`OrderStateMachineConfig`（全模块唯一一处）

## 1. 目录结构

```
org.asura.statemachine
├── AsuraStatemachineApplication      启动类
├── config/OrderStateMachineConfig    状态机定义：状态、终态、6 条转移、StateMachineService Bean
├── domain/                           Order(record) / OrderStatus / OrderEvent
├── persist/
│   ├── InMemoryOrderRepository       订单存储（换 JPA 只换这个类）
│   └── OrderStateMachinePersister    状态机 restore/persist，把状态机对齐到订单表
├── service/
│   ├── OrderStateMachineService      创建、查询、可执行事件、发送事件
│   └── exception/                    OrderException 及 4 个子类（404/409/400）
└── web/
    ├── OrderController               4 个端点
    ├── dto/                          CreateOrderRequest / TransitionRequest / OrderView / OrderEventView
    └── exception/ApiExceptionHandler ProblemDetail 错误响应
```

职责边界：`domain` 不依赖 Spring；`persist` 只管读写，不判断业务；`web` 只管协议转换；状态机只在 service 里被驱动。

## 2. 启动

```bash
mvn -pl asura-statemachine -am spring-boot:run
# 或
mvn -pl asura-statemachine -am -DskipTests=true package
java -jar asura-statemachine/target/asura-statemachine-1.6.10-SNAPSHOT.jar
```

启动约 3 秒，无外部依赖（订单存在内存里，重启即清空）。

## 3. 接口

| 方法 | 路径 | 说明 | 成功码 |
| :--- | :--- | :--- | :--- |
| POST | `/api/orders` | 创建订单，`orderNo` 必填且唯一 | 201 + `Location` |
| GET | `/api/orders` | 订单列表 | 200 |
| GET | `/api/orders/{orderId}` | 订单详情（含 `statusDescription`） | 200 |
| GET | `/api/orders/{orderId}/events` | **当前可执行的事件** | 200 |
| POST | `/api/orders/{orderId}/events` | 发送事件，body `{"event":"PAY"}` | 200 |

### 创建订单

```bash
curl -s -X POST localhost:8099/api/orders \
  -H 'Content-Type: application/json' \
  -d '{"orderNo":"SO-1001","createdBy":"alice","remark":"加急"}'
```

```json
{"orderId":"9eb37327-...","orderNo":"SO-1001","status":"CREATED","statusDescription":"已创建",
 "createdBy":"alice","remark":"加急","createdAt":"2026-12-08T11:05:34Z","updatedAt":"2026-12-08T11:05:34Z"}
```

`orderId` 是服务端生成的 UUID。请求体里带 `orderId` 会被忽略——客户端给的标识不可信。

### 查询可执行事件

```bash
curl -s localhost:8099/api/orders/$OID/events
# [{"event":"PAY","description":"支付"},{"event":"CANCEL","description":"取消"}]
```

这个接口直接由转移表推导（`stateMachine.getTransitions()` 过滤源状态），前端据此渲染按钮，不用再抄一份状态字典。

### 发送事件

```bash
curl -s -X POST localhost:8099/api/orders/$OID/events \
  -H 'Content-Type: application/json' -d '{"event":"PAY"}'
```

### 错误响应

全部是 `application/problem+json`。非法流转会带上"现在还能做什么"：

```bash
curl -s -X POST localhost:8099/api/orders/$OID/events \
  -H 'Content-Type: application/json' -d '{"event":"PAY"}'   # 已支付订单再支付
```

```json
{"detail":"订单当前状态 PAID 不允许执行 PAY","status":409,"title":"状态流转不被允许",
 "currentStatus":"PAID","rejectedEvent":"PAY","allowedEvents":["SHIP","REFUND"]}
```

| 场景 | 状态码 | `title` | 附加字段 |
| :--- | :--- | :--- | :--- |
| 订单不存在 | 404 | 订单不存在 | — |
| 非法流转 / 终态后再发事件 | 409 | 状态流转不被允许 | `currentStatus`、`rejectedEvent`、`allowedEvents` |
| 订单号重复（含首尾空白归一化后重复） | 409 | 订单号已存在 | — |
| 状态被并发推进（多实例才会出现） | 409 | 状态已被并发修改 | — |
| 未知事件 | 400 | 未知事件 | — |
| 字段校验失败 | 400 | 参数校验失败 | `errors`（field → message） |
| 请求体不是合法 JSON / 类型不对 | 400 | 请求体格式错误 | — |
| 请求体带未知字段（字段拼错、想指定 `orderId`） | 400 | 请求体格式错误 | `field` |
| 路径不存在 | 404 | 接口不存在 | `detail` 带路径 |
| 方法不对 | 405 | 请求方法不支持 | 保留 `Allow`，`detail` 列可用方法 |
| `Content-Type` 不对 | 415 | 不支持的请求类型 | `detail` 列可用类型 |
| `Accept` 不对 | 406 | 不支持的响应类型 | 固定 `application/problem+json` |
| 其它未接住的异常 | 500 | 服务内部错误 | 只有一句中文，不含堆栈 |

`title` 由每个异常子类自己给（`OrderException.getTitle()`），不按状态码推导——409 背后是"订单号重复"
和"状态被并发推进"两件不同的事，统一成「状态冲突」等于没信息。

### 状态转移

```
CREATED --PAY--> PAID --SHIP--> SHIPPED --DELIVER--> DELIVERED --COMPLETE--> COMPLETED(终态)
CREATED --CANCEL--> CANCELLED(终态)
PAID    --REFUND--> REFUNDED(终态)

# PAID 没有 CANCEL 出口：钱已经付出去了，“取消”和“退款”都到终态，
# 下游对账时无法从状态区分这笔钱要不要退，所以已付款订单只能走 REFUND。
```

## 4. 容易踩的坑

1. **`restore()` 必须真的恢复状态**。`StateMachinePersister.restore` 若直接 `return stateMachine`，状态机永远从 `CREATED` 开始，表现为"已发货的订单还能再支付一次"。正确做法是 `resetStateMachine`：
   ```java
   StateMachineContext<OrderStatus, OrderEvent> context =
           new DefaultStateMachineContext<>(savedStatus, null, null, null);
   stateMachine.getStateMachineAccessor().doWithAllRegions(access -> access.resetStateMachine(context));
   ```
2. **spring-statemachine 4.x 不自动注册 `StateMachineService`**（3.x 有）。用 `@EnableStateMachineFactory` 后仍需自己声明：
   ```java
   @Bean
   StateMachineService<OrderStatus, OrderEvent> stateMachineService(StateMachineFactory<OrderStatus, OrderEvent> factory) {
       return new DefaultStateMachineService<>(factory);
   }
   ```
3. **必须 `releaseStateMachine`**。`acquireStateMachine(id)` 会在工厂里缓存实例，用完不释放就是一次一个的内存泄漏。放在 `finally` 里。
4. **不要在业务层重建状态**。曾经的做法是按目标状态硬编码事件链（`SHIPPED` 就重放 `PAY` + `SHIP`），等于把转移表抄进代码，改一处漏一处；状态本来就是持久化字段，直接读订单即可。
5. **`@EnableStateMachineFactory` 而不是 `@EnableStateMachine`**。单例状态机只能服务一个业务实体，第二个订单会串状态。
6. **终态用 `.end(...)` 声明**。到达终态后状态机自动停止，后续 `sendEvent` 返回 `false`，天然拒绝"完成后取消"。
7. **不要开 `@ExceptionHandler(Exception.class)` 兜底**。它会把 Spring 自己的 400/405/415 全变成 500——本模块改造前的基线测试就是这么红的（缺 query 参数返回 500）。只翻译业务异常，框架异常交给 `ResponseEntityExceptionHandler`。
   但"交给父类"≠"不用管"：`ResponseEntityExceptionHandler` 默认把 Spring 的英文原话原样塞进 `detail`
   （`No static resource api/nope.`、`Method 'PUT' is not supported.`、`Content-Type 'text/plain…' is not supported.`、
   `Acceptable representations: […]`），业务异常全是中文、一到这四个出口就变英文。
   要覆写 `handleExceptionInternal` 逐条翻中文；406 还要显式 `Content-Type: application/problem+json`，
   否则内容协商已经失败，响应体会被写成空。
8. **事件放请求体，不放 query**。它是写操作的核心指令，需要校验、需要出现在访问日志里；`?event=XXX` 还容易被浏览器历史/代理记录下来。
9. **不要为每个事件开一个端点**。`/pay`、`/ship`、`/cancel`… 六个端点和 `/{id}/events` 完全重复，加一个状态就要改 URL、改测试、改前端三处。
10. **状态机上不要挂 `@Transactional` 却连数据库都没有**。示例里没有事务边界，照抄到真实项目要自己加上，并确认状态变更和业务写入在同一个事务里。
11. **同一个 orderId 的流转必须串行**。`DefaultStateMachineService` 按 machineId 缓存实例，两个并发请求拿到的是**同一个 `StateMachine` 对象**：A 读到 `CREATED`、B 也读到 `CREATED`，两笔 `PAY` 都会返回 `true`，同一笔支付被记两次。`OrderStateMachineService` 用固定 64 个分段锁（`Math.floorMod(orderId.hashCode(), 64)`）把"取实例 → restore → 发事件 → persist"整段串起来；不用 `Map<orderId, Lock>` 是因为删条目时有经典竞态：A 持锁、B 已取到同这把锁在等，A 删掉条目后 C 会拿到一把新锁，B 和 C 于是同时进入。
12. **"先查订单号再保存"挡不住并发重复**。`findByOrderNo(...).isEmpty()` 之后两个线程都能走到 `save`，落两张同号订单。仓储提供 `saveIfOrderNoAbsent`（`ConcurrentHashMap.putIfAbsent` 占位），对应真实库的 `orderNo` 唯一索引 + 捕获 `DuplicateKeyException`。同理 `updateStatus` 用 `computeIfPresent` 只改状态，先查整行再整行写回会把并发期间别人改的字段覆盖成旧值。
13. **`persist` 只写“目标状态”会状态回退**。`updateStatus` 保证的是“不覆盖其它字段”，不是“这次基于的状态没变过”。多实例（或有人直接改库）时，A 与 B 都 restore 到 `CREATED`，A 付完款写 `PAID`，B 随后落地 `CREATED→CANCELLED`，已付款订单被打回 `CANCELLED`。正确做法是把 restore 读到的状态作为条件带进写回（`UPDATE orders SET status=? WHERE order_id=? AND status=?`）：本模块 restore 把读到的状态放进 `ExtendedState`，`persist` 取出做 `updateStatusIfMatches`，对不上抛 `StaleOrderStatusException`（409），不静默覆盖。真实库上这张表还要有 `order_no` 唯一索引与状态列的乐观锁/版本号。
14. **`@NotBlank` 拦不住首尾空白，唯一键会被空格绕过**。`" SM-001 "` 和 `"SM-001"` 都是合法字符串，
   不 trim 就直接进索引：客户端多打一个空格就下了两单、扣两次款，而"唯一索引"一点没起作用
   （真实库里两边是两条不同的索引值，同样挡不住）。归一化要放在 **service 入口**——只靠 DTO 校验漏掉
   其它调用方，只靠仓储漏掉 HTTP 层。`OrderStateMachineService.create` 先 `normalise(orderNo)` 再判空再当键用；
   `createdBy`/`remark` 同样处理，全空白转 `null`，不要把一串空格存进去再原样吐给前端。
   只做首尾空白，不做大小写折叠/全角半角——那是业务规则，服务层不该替调用方决定。

15. **未知字段默认被 Jackson 静默忽略，比报错更难查**。字段拼成 `orderNoX`、`eventName`，服务端一句提示都没有：
   能过 `@NotBlank` 的照跑，过不了的只回一句"orderNo 不能为空"，客户端盯着自己明明填了的字段无从下手。
   更糟的是客户端传 `orderId` 想指定主键——静默忽略后服务端自己生成，客户端以为生效了，拿那个 id 去查单一律 404。
   打开 `spring.jackson.deserialization.fail-on-unknown-properties: true`，并在
   `handleHttpMessageNotReadable` 里从 `getMostSpecificCause()` 剥到 Jackson 的
   `UnrecognizedPropertyException`，点名未知字段并给一个 `field` 键，前端才能标红那个输入框。
   解析异常类型用反射读 `getPropertyName`，别为了取一个字段名把 Jackson 异常类拉进 handler 的编译依赖。

16. **已付款订单不要留 `CANCEL` 出口**。“取消”和“退款”都通向终态，两条路并存时，下游拿到一个 `CANCELLED` 无法判断这单收没收到钱、要不要退款。只保留 `CREATED→CANCELLED`（未付款）与 `PAID→REFUNDED`（已付款）；发货后的退货退款应该再加 `SHIPPED/DELIVERED→REFUNDED`，而不是复用 `CANCEL`。

## 5. 测试

```bash
# 单元：73 条，行 307/307、分支 58/58、方法 97/97、类 20/20
mvn -B -ntp -pl asura-statemachine -am test -o

# 集成：14 条 HTTP 行为，走 8099 端口同等路径，约 15s，不需要 Docker（本模块无数据库）
mvn -B -ntp -pl asura-statemachine -am verify -Pintegration
```

- `OrderApiIT`（14 条）：201、**客户端传 orderId 直接 400 并点名未知字段**、**首尾空白不能绕过订单号唯一性**、**createdBy/remark 全空白归一化成 null**、**字段拼错 400 带 `field`**、**404/405/415/406 四个框架出口中文**、未知订单 404、非法流转 409 带 `allowedEvents`、终态拒绝、`statusDescription`、跨请求状态持久（重复 PAY 必须 409）、可执行事件列表（PAID 只剩 `SHIP/REFUND`）、**已付款再 CANCEL 必须 409 且状态不变**、未知事件 400、缺 `orderNo` 400。
- `OrderStateMachineServiceTest`（16 条，`@SpringBootTest` 用真状态机）：服务端字段、**订单号 trim 后撞唯一键仍是 409**、**空白文本归一化成 null**、重复订单号 409、404、可执行事件推导、PAY 落库、非法流转上下文、跨 acquire 持久化、终态、取消/退款两条出口、**已付款不能 CANCEL**、**orderNo 为空/空白在服务端就拒绝**、`findAll`、**并发 8 线程同发 `PAY` 只准成功 1 次**、**并发 8 线程同订单号只准落 1 单**。
- `InMemoryOrderRepositoryTest`（11 条）：按 id/orderNo 存取、`findAll` 排序 + 同毫秒按 id 兜底、`updateStatus` 保留其它字段、更新不存在返回空、**`updateStatusIfMatches` 命中/状态不符时一个字段都不改/订单不存在**、`saveIfOrderNoAbsent` 重复返回空且不覆盖、并发抢同一订单号只成功 1 次、`findByOrderNo` 拿最新状态（索引不留快照）。
- `OrderStateMachinePersisterTest`（8 条）：两个方向的持久化、restore 把快照写进 `ExtendedState`、**条件更新命中才落地并清掉快照**、**快照与库里状态不符时拒绝落地（409）**、无 `ExtendedState` 时照常恢复、快照里躺的是别的类型时退化为“订单存在才写”；`OrderStateMachineAllowedEventsTest`（1 条，mock 转移表，覆盖无 source / 无 trigger 两种转移）。
- `OrderTest` / `OrderStatusTest` / `OrderEventTest` / `OrderExceptionsTest` / `OrderViewTest` / `RequestValidationTest` / `ApiExceptionHandlerTest`（12 条）/ `OrderControllerTest` / `AsuraStatemachineApplicationTest`：领域不可变、枚举解析、异常携带 HTTP 状态**与各自的 `title`**、DTO 校验、异常翻译、控制器、入口类 `main` 委托。
  `ApiExceptionHandlerTest` 这一轮从 5 条扩到 12 条，专钉框架出口：404 的 `detail` 不带 `No static resource`、
  405 列可用方法且无允许集合时写「无」、415 列可用 Content-Type、406 强制 `application/problem+json`、
  未覆盖状态码 4xx/5xx 各一句兜底且不泄漏原始异常文本、未知字段点名、`unrecognizedFieldOf` 对 null /
  非 Jackson 异常 / 同名无 `getPropertyName` 的假异常都要安全返回 null（反射失败不能把 400 变成 500）。

三条关键回归：`stateSurvivesAcrossRequests`（第 1 条坑——`restore()` 退回空实现就红）、`concurrentPayOnlyOneSucceeds`（第 11 条坑——去掉分段锁后 8 个线程会一起成功）、`persistRejectsStaleStatus`（第 13 条坑——`persist` 退回无条件 `updateStatus` 就红）。

## 6. 上生产前请自查

1. `InMemoryOrderRepository` 换成真正的持久化（JPA / MyBatis），并给 `orderNo` 加唯一索引——内存版本的 `putIfAbsent` 去重只在单实例内有效，多实例仍需数据库唯一约束兜底（捕获 `DuplicateKeyException` 转 409）。
2. 状态变更与业务写入需要事务。当前没有 `@Transactional`，因为示例没有数据源；真接数据库时加在 service 的 `sendEvent` 上。状态写回必须带上条件（`WHERE status = 读到的状态`，或版本号），受影响行数为 0 时按 `StaleOrderStatusException` 处理——否则多实例下依然会状态回退。
3. 多实例部署要把 `StateMachineContext` 持久化到共享存储（`StateMachinePersist` + Redis/JPA），否则 A 实例的状态机不知道 B 实例改过状态；单实例下"状态放订单表 + 每次 restore"已经够用。
4. `sendEvent` 目前不幂等：同一个事件重复提交，第二次是 409 而不是"静默成功"。对外 API 建议让调用方带幂等键。
5. 事件发送前没有鉴权。真实场景要校验"谁能发货""谁能退款"，这一步应放在 service 入口，而不是控制器里。
6. 需要审计轨迹（谁在什么时候推进了状态）时，在 `persist` 里追加一张状态流水表，而不是去翻应用日志。