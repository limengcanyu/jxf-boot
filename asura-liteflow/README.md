# asura-liteflow

LiteFlow 2.16 的编排示例：下单链路（校验 → 计价 → 折扣分支 → 扣库存 → 支付 → 并行通知/审计）。
流程写在规则文件里，Java 只负责"每个节点做什么"。

- 端口：**8100**
- 规则文件：`src/main/resources/config/flow.el.xml`
- 入口：`POST /api/orders/place`

## 1. 目录结构

```
org.asura.liteflow
├── AsuraLiteflowApplication      启动类（注册 PaymentProperties）
├── config/PaymentProperties      支付限额配置（demo.payment.single-limit）
├── domain/                       OrderContext / StockItem / Coupon / PlaceOrderResult
├── persist/InMemoryStockRepository  库存存储（换数据库只换这个类）
├── service/
│   ├── PricingService            计价规则（纯函数，可直接单测）
│   ├── StockService              查货、扣减、补偿
│   ├── PaymentGateway            支付渠道（超限额拒付）
│   ├── NotificationGateway       通知网关（demo.notify.fail 模拟不可达，演示旁路降级）
│   ├── AuditRecorder             审计出口（接口，便于把"写不进审计表"注入进来测）
│   ├── Slf4jAuditRecorder        默认实现：只打一行审计日志
│   ├── OrderFlowService          唯一接触 FlowExecutor 的地方
│   └── exception/                OrderFlowException 及 4 个子类
├── flow/                         9 个 LiteFlow 组件，一个节点一个类
└── web/                          Controller + dto + ProblemDetail 处理器
```

**组件只做三件事**：从 `OrderContext` 取数、调 service、把结果写回上下文。规则全在 service 里，
这样计价逻辑可以脱离 LiteFlow 单测（`PricingServiceTest` 4 条不启 Spring）。

## 2. 启动

```bash
mvn -pl asura-liteflow -am spring-boot:run
```

启动约 4 秒，无外部依赖。

## 3. 接口

### 下单

```bash
curl -s -X POST localhost:8100/api/orders/place \
  -H 'Content-Type: application/json' \
  -d '{"skuId":"SKU-1","quantity":4,"couponCode":"SAVE50"}'
```

```json
{"orderNo":"SO-20261208191938-1768","skuId":"SKU-1","skuName":"机械键盘","quantity":4,
 "originalAmount":400.00,"discountAmount":50.00,"payableAmount":350.00,
 "executedNodes":["validate","price","vip","coupon","stock","payment","notify","audit"],
 "bypassFailures":[],"costMillis":2}
```

`executedNodes` 是这条链真实走过的节点顺序——排查"为什么没打折"时先看它，比翻日志快。
`bypassFailures` 是"订单已经成立、但支付之后的通知/审计没成功"的节点 id：非空时 HTTP 仍是 200，
但调用方必须知道这条单需要补发/重记，不能因为它返回成功就当作一切正常。

### 预置数据

| SKU | 商品 | 单价 | 库存 |
| :--- | :--- | :--- | :--- |
| SKU-1 | 机械键盘 | 100.00 | 10 |
| SKU-2 | 4K 显示器 | 3999.00 | 3 |
| SKU-3 | 鼠标垫 | 50.00 | 0 |

### 错误响应

| 场景 | 状态码 | `title` | 附加字段 |
| :--- | :--- | :--- | :--- |
| 库存不足 | 409 | 库存不足 | `skuId` / `required` / `available` |
| 支付超限 | 409 | 支付被拒 | `amount` / `singleLimit` |
| 商品不存在、未知优惠券 | 400 | 下单失败 | — |
| 缺字段、字段越界 | 400 | 参数校验失败 | `errors`（字段名 -> 文案） |
| JSON 坏掉 | 400 | 请求体格式错误 | — |
| 字段类型不匹配（`"quantity":"abc"`） | 400 | 请求体格式错误 | `field` = `quantity` |
| 未知字段（把 `vip` 写成 `isVip`） | 400 | 请求体格式错误 | `field` = `isVip` |
| 路径不存在 | 404 | 接口不存在 | `detail` 带请求路径 |
| 方法不对 | 405 | 请求方法不支持 | 保留 `Allow` 头，`detail` 列出可用方法 |
| `Content-Type` 不对 | 415 | 不支持的请求类型 | `detail` 列出可用类型 |
| `Accept` 不对 | 406 | 不支持的响应类型 | 响应 `Content-Type` 固定 `application/problem+json` |
| 组件自己崩了 | 500 | 流程执行失败 | — |

框架自己抛的 4xx 走 `handleExceptionInternal` 统一翻中文——Spring 默认会把
`Method 'GET' is not supported.`、`No static resource api/nope.` 这类英文原话直接塞进 `detail`，
前端还得自己翻译；这个示例里全部换掉，但保留「哪个方法不支持、支持哪些类型」这类可操作信息。

### 规则文件

```xml
<chain name="orderPlaceChain">
    THEN(
        validate,
        price,
        IF(vip, vipDiscount, coupon),
        stock,
        payment,
        WHEN(notify, audit)
    );
</chain>
```

改流程只改这个文件：加节点、换顺序、把 `WHEN` 改回串行，都不用动 Java。

## 4. 容易踩的坑

1. **`rollback()` 只对有副作用的节点才有意义**。`stock` 扣了库存就必须能在支付失败时还回去；
   `price` 只算了个数，不需要 rollback。别给每个组件都写个空 `rollback()` 充数。
2. **并行节点里共享上下文必须线程安全**。`WHEN` 是真并行（本项目走虚拟线程，日志里能看到 `virtual-72`），
   `OrderContext.executedNodes` 用 `CopyOnWriteArrayList`，普通 `ArrayList` 会丢记录。
3. **`IF` 的条件节点必须是 `NodeBooleanComponent`**，并且在条件节点里不要改业务数据——它只负责分流。
   `processBoolean()` 返回 `true` 走第一个分支。
4. **业务规则的异常要在组件里抛，不要在组件里 catch 后返回默认值**。链的失败语义靠异常传递；
   吞掉异常会让 `LiteflowResponse.isSuccess()` 变成 true，重试和补偿全部失灵。
   （唯一例外是"支付之后才发生的旁路节点"，见第 11 条——那种节点本来就该降级。）
5. **失败要分清 400/409/500**。库存不足、支付超限是"现在不能做"（409），参数错是 400，
   组件自己 NPE 才是 500。`OrderFlowService.translate()` 负责这件事，别让 NPE 伪装成"参数错误"。
6. **Boot 4 的 Jackson 3 对 record 里的原始类型字段很敏感**：请求体少一个 `int`/`boolean` 字段，
   直接报 `Cannot map null into type boolean`，而它被包装成"请求体无法解析"，指向 JSON 而不是"缺字段"。
   请求体一律用包装类型 + `@NotNull`（本模块改造前就是这样踩的）。
7. **`@ExceptionHandler(Exception.class)` 兜底会把框架的 400 变成 500**。只翻译自己的异常，
   框架异常交给 `ResponseEntityExceptionHandler`；框架那批 4xx 的英文文案在 `handleExceptionInternal` 里改。
8. **规则文件名后缀 `.el.xml` 决定解析方式**。写成 `flow.xml` 会被当成普通 XML（组件式）解析，
   EL 表达式直接报错。改 `liteflow.rule-source` 时一定要带对后缀。
9. **`print-execution-log` 默认开着**，每跑一条链刷一串控制台日志。示例里关掉，改用自己的结构化日志。
10. **不要在组件里互相注入、互相调用**。节点之间只通过上下文通信；组件 A 调组件 B 会让流程藏进代码，
    规则文件不再可信。
11. **支付成功之后不能再有"会失败"的节点**。`WHEN(notify, audit)` 排在 `payment` 后面，任一节点抛异常，
    LiteFlow 就把整条链判失败并逆序回滚——`stock` 的 `rollback()` 会把库存还回去，而钱已经收了：
    **货放出去了、钱也收了单却报失败**，用户重试还会再扣一次库存、再付一次款。两道闸：
    ①`WHEN` 里**每个**旁路节点（`notify`、`audit`）都自己 try-catch，只记 `context.markBypassFailed(...)`，不抛——
    只给 `notify` 加、漏掉 `audit`，审计表一不可写就是同一个"钱收了单报失败"；
    ②`StockComponent.rollback()` 里看到 `context.isPaid()` 就拒绝回滚并 `log.error`——这道闸兜住"以后有人往链尾加节点又忘了吞异常"。
    真正接入短信/推送时，旁路失败要落重试表或 MQ，不能只打日志；并且必须回传给调用方，
    否则 200 响应里没有任何痕迹，对账方永远不知道通知没发出去（`bypassFailures` 就是干这个的）。
    `demo.notify.fail=true` 复现通知失败（`NotifyFailureIT`），`AuditFailureIT` 复现审计失败。
12. **Jackson 默认静默忽略未知字段**，这是比 500 更难查的坑：客户端把 `vip` 写成 `isVip`，
   服务端照常 200、VIP 用户按原价成单，日志里没有任何异常。本模块把
   `spring.jackson.deserialization.fail-on-unknown-properties` 打开，让拼错字段直接 400 并点名。
   对外接口一旦发布过，就要权衡"加字段的向前兼容"，那时只能靠契约测试而不是这条开关。
13. **金额字段的 `scale` 也得统一**。`BigDecimal.ZERO` 的 scale 是 0，`PricingService` 算出来的
    是 `200.00`（scale 2）：没走任何折扣时，同一个响应里会出现 `"originalAmount":200.00` 配
    `"discountAmount":0`——JSON 上没差，字符串比对、对账文件和前端展示全都不一样。`OrderContext`
    里所有金额写入都过一遍 `money()`（`setScale(2, HALF_UP)`），零点也用 `new BigDecimal("0.00")`。
    顺带一提 `BigDecimal.equals` 比 scale，`isEqualByComparingTo` 不比，断言金额要用后者，
    要断言格式只能用 `toPlainString()`。
14. **`getMostSpecificCause()` 才是 Jackson 的异常**。`HttpMessageNotReadableException` 包装层没有
   `getPath()`，直接从它身上取字段路径永远是空的；要先把 cause 剥出来，
   再拼 `items[0].qty` 这种路径给前端。

## 5. 测试

```bash
# 单元测试 86 条，不启 Spring、不需要 Docker，行覆盖 392/392 = 100%，分支 74/74、方法 117/117
mvn -B -pl asura-liteflow -am test -Dtest='!*IT'

# 集成测试 19 条（6 条链路行为 + 11 条 HTTP + 1 条旁路失败 + 1 条审计失败），约 12 秒，不需要 Docker
mvn -B -pl asura-liteflow -am test -Dtest='*IT'
```

单元按"一个节点一组"组织，每个节点都测两件事：成功时**留痕**、失败时**不留痕**。

| 测试类 | 条数 | 卡住的行为 |
| :--- | :--- | :--- |
| `PricingServiceTest`（原有） | 4 | 原价、VIP 九折、券门槛、未知券报错、空白券码当没传 |
| `ValidateComponentTest` | 4 | 数量 0/负数/100 件都拒；商品不存在报 400 而不是 409；通过时带回商品名 |
| `PriceComponentTest` | 2 | 原价 = 单价×数量并同时写成应付初值；商品消失不能算出 0 元 |
| `CouponComponentTest` | 4 | 满 300 减 50；未达门槛减 0 不报错；没传券减 0；未知券 400 |
| `VipComponentTest` | 2 | 条件节点也留痕；true/false 分别走 VIP 折扣与优惠券 |
| `VipDiscountComponentTest` | 1 | 九折：200 减 20 |
| `StockComponentTest` | 5 | 扣减成功打标记；**库存不足不能打标记**；回滚只还一次；没扣过回滚是空操作；**已支付后拒绝回滚** |
| `PaymentComponentTest` | 2 | 成功留痕；超限抛出触发回滚且不留 payment 痕 |
| `NotifyComponentTest` / `AuditComponentTest` | 2 + 2 | 正常只留痕；**网关抛异常时吞掉并记 `bypassFailures`** / 审计正常留痕不改金额、**审计抛异常也吞掉并记 `bypassFailures`** |
| `Slf4jAuditRecorderTest` | 1 | 默认审计实现只打日志：不抛异常、不改上下文的金额与轨迹 |
| `NotificationGatewayTest` | 2 | 正常发送不抛；`demo.notify.fail=true` 时抛出去交给调用方降级 |
| `OrderFlowServiceTest` | 6 | 成功组装结果（含 `bypassFailures` 透传）；上下文必须作为第三个参数传给引擎；业务异常原样抛（不抹成 500）；非业务异常包成 500 并保留 cause；无 cause 也不 NPE |
| `OrderFlowControllerTest` | 3 | 200 契约（含 `bypassFailures`）、vip/券码透传、库存不足异常向上抛 |
| `ApiExceptionHandlerTest` | 14 | 409 带 skuId/限额；4xx 标题「下单失败」、5xx「流程执行失败」；校验错误按字段去重；坏 JSON 400；类型不匹配给出 `field`；未知字段点名 `isVip`；404/405/415/406 中文化且保留 `Allow`、强制 problem+json；嵌套数组路径 `items[0].qty` |
| `InMemoryStockRepositoryTest` | 6 | 扣减要么全成要么不成；扣到 0 允许、再扣失败；restore/reset |
| `StockServiceTest` / `PaymentGatewayTest` | 5 + 3 | 不存在商品 vs 库存不足的状态码区别；数量 0/负数直接拒（否则库存会被加回去）；刚好等于限额放行（`>` 不是 `>=`） |
| `OrderContextTest` / `CouponTest` / `StockItemTest` / 两个 DTO / `PaymentPropertiesTest` / 启动类 | 7 + 3 + 1 + 1 + 1 + 2 + 1 | 折扣累加且应付不为负、**金额 scale 固定两位**、轨迹是快照、券码大小写不敏感、`vip` 为 null 当 false、限额兜底 5000 |

节点单测的关键手法：节点从 LiteFlow 的 Slot 取上下文，`spy(new XxxComponent(dep))` 后
`doReturn(context).when(component).getContextBean(OrderContext.class)`，就能脱离引擎直接调 `process()`。

集成测试：

- `OrderFlowIT`（6 条）：普通下单的节点顺序与金额、VIP 分支不打券、券满门槛才生效、
  库存不足不扣成负数、**支付被拒后库存回到 3 且下一单仍能扣**、商品不存在在 `validate` 就拦下。
- `OrderApiIT`（11 条）：200 契约、库存不足 409 带 `available`、支付被拒 409 带 `singleLimit`、
  缺字段 400 指向字段、坏 JSON 400 而不是 500；未知字段 400 点名 `isVip`、类型不匹配带 `field`、
  框架 404/405/415/406 四条出口标题全中文。
- `NotifyFailureIT`（1 条，`demo.notify.fail=true`）：通知网关必挂时下单照样成功、库存保持已扣、
  `notify`/`audit` 都留痕（证明是"降级"而不是"被跳过"）、`bypassFailures = ["notify"]` 随响应回传。
- `AuditFailureIT`（1 条，`@MockitoBean` 让 `AuditRecorder` 必挂）：审计写不进去时订单照样成立、
  库存保持已扣、`bypassFailures = ["audit"]`——只让 `notify` 降级而漏掉 `audit`，这条立即红。

最有价值的三条：`paymentRejectedRollsBackStock` 是第 1 条坑的回归测试——删掉 `StockComponent.rollback()` 立即红；
`notifyFailureKeepsOrderAndStock` 与 `auditFailureKeepsOrderAndStock` 是第 11 条坑的两个半边——
分别让 `NotifyComponent`、`AuditComponent` 不再吞异常，库存都会被回滚到 10（已付款的那道闸拦住，
但接口变成 500），两条立即红。

## 6. 上生产前请自查

1. `InMemoryStockRepository` 换成数据库，扣减改成 `UPDATE ... WHERE available >= ?` + 判断影响行数，
   不要在应用里"先查再改"。
2. 组件里的 `rollback()` 是**同步补偿**，不是事务。涉及多库/多服务时，回滚本身也会失败，
   需要补偿重试表或 Saga 编排，别把 LiteFlow 的 rollback 当成分布式事务。
   同时给补偿加"前置条件"：只有"不可逆点"（收款、发货）之前的步骤才允许回滚，之后只能走退款/冲正。
3. 链路执行默认在调用线程上同步跑（除 `WHEN`）。慢节点要配 `liteflow.thread-executor` 或拆成异步任务，
   否则一个下游超时会拖垮整个接口。
4. 规则文件从 `classpath` 改成配置中心/DB（`liteflow.rule-source` 支持多种来源），
   并确认改规则后 `flowExecutor.reloadRule()` 的生效范围——热更新不该需要重启。
5. 组件里不要写业务规则的判断链（`if (amount > 300) ...`），一律下沉到 service；
   测试用 service，不用伪造成"跑一条链看看"。
6. 审计要真落库（`AuditRecorder` 换成写表/MQ 的实现），并给 `bypassFailures` 建一张重试表：
   响应里回传只是让调用方知道，真正的补偿靠后台任务按订单号重放。
7. 需要"某节点失败继续走"时用 `isContinueOnError()`，需要"失败走兜底"时用 `@FallbackCmp`，
   两者都会掩盖错误，必须在日志和监控里留痕。