# asura-temporal

Temporal 工作流示例模块：一个订单流程走"小额直接支付 / 大额人工风控 / 支付失败转退款确认"三条分支，用信号（Signal）推进、用查询（Query）读状态、用活动（Activity）落业务动作。

## 1. 这个模块解决什么问题

- 一个带人工介入点的工作流怎么写：`Workflow.await(timeout, condition)` 等信号，超时怎么办；
- 工作流怎么和 Spring 共存：`WorkflowClient` 是普通 bean，工作流实例**不是**——它由 Temporal 运行时创建；
- 活动怎么注入业务依赖（`PaymentClient`、Mapper），以及活动的重试策略为什么必须显式设上限；
- 长流程怎么暴露 HTTP 接口：为什么启动后必须立刻返回、不能同步 `getResult()`。

## 2. 运行前提

需要一个 Temporal server。用官方开发镜像最快（内存持久化，自带 Web UI）：

```bash
docker run -d --name asura-temporal-server -p 7233:7233 -p 8233:8233 \
  temporalio/temporal:latest server start-dev --ip 0.0.0.0
```

然后：

```bash
mvn -pl asura-temporal -am clean package -DskipTests=true
java -jar asura-temporal/target/asura-temporal-1.3.0-SNAPSHOT.jar
```

数据库默认连本地真实 MySQL（`jdbc:mysql://127.0.0.1:3306/asura_temporal`，库不存在自动建），
账号 `root` / `PassW0rd321`，可用 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` 覆盖；
起库一行命令：

```bash
docker run -d --name asura-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

`schema.sql` 是 `CREATE TABLE IF NOT EXISTS` 写法（`spring.sql.init.mode=always`），
表在就跳过，**不会清掉已有订单**；`prod` profile 把 `sql.init` 关掉，结构变更交给迁移工具。

## 3. 工作流与状态机

`OrderWorkflow.processOrder(orderId, amount)` 的完整状态流转：

| 状态 | 触发条件 | 下一步 |
| --- | --- | --- |
| `RUNNING` | 工作流刚启动 | 金额 ≤ 1000 直接进 `PROCESSING`；否则 `WAITING_RISK_APPROVAL` |
| `WAITING_RISK_APPROVAL` | 金额 > 1000 | 收到 `approveRisk(true)` → `RISK_APPROVED`；`false` → `RISK_REJECTED`；30 分钟无响应 → `RISK_TIMEOUT` |
| `PROCESSING` | 风控通过或小额订单 | 活动 `processPayment` 成功 → `PAID`；抛异常 → `WAITING_REFUND_CONFIRM` |
| `WAITING_REFUND_CONFIRM` | 支付网关失败 | 收到 `confirmRefund(true)` → `REFUND_INITIATED`；`false` 或超时 → `REFUND_REJECTED` |

返回值只有两种：`SUCCESS`（走到 `PAID`）和 `FAILED`（其余终态）。

## 4. HTTP 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/orders` | 建单并启动工作流，返回 `202` + `workflowId`；`orderId` 为空返回 `400` |
| `GET` | `/orders/{orderId}` | 查落库记录（MySQL 的 `order_info` 表）；查不到返回 `200` + 空 body |
| `GET` | `/workflow/{workflowId}/query/status` | 查工作流当前状态 |
| `POST` | `/workflow/{workflowId}/signal/approveRisk` | 风控审批，body `{"approve": true}` |
| `POST` | `/workflow/{workflowId}/signal/confirmRefund` | 退款确认，body `{"confirm": true}` |

实测（`server.port=8143`）：

| 操作 | 结果 |
| --- | --- |
| `POST /orders` `{"orderId":"s1","amount":99}` | `202`，`{"orderId":"s1","workflowId":"order-workflow-s1","status":"ACCEPTED"}` |
| 查 `s1` 状态 | `PAID` |
| `POST /orders` `{"orderId":"s-fail","amount":99}` 后立即查 | `WAITING_REFUND_CONFIRM`（订单号含 `fail` 即模拟网关拒绝） |
| 对 `s-fail` 发 `confirmRefund:true` 后查 | `REFUND_INITIATED` |
| `POST /orders` `{"orderId":"s-big","amount":5000}` 后查 | `WAITING_RISK_APPROVAL` |
| 对 `s-big` 发 `approveRisk:true` 后查 | `PAID` |
| 对 `s-big2` 发 `approveRisk:false` 后查 | `RISK_REJECTED` |
| `POST /orders` `{"amount":1}` | `400`，`{"error":"orderId 不能为空"}` |

## 5. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8143` | 原值 8080 与 `asura-admin` 冲突 |
| `spring.application.name` | `asura-temporal` | 原值是旧项目名 `spring-boot-temporal` |
| `DB_URL` | `jdbc:mysql://127.0.0.1:3306/asura_temporal?createDatabaseIfNotExist=true...` | 开发与生产同一个库，只换环境变量 |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / `PassW0rd321` | 本机 Docker 默认值，原来硬编码 `yourpassword` |
| `spring.sql.init.mode` | `always`（`prod` 为 `never`） | 建表脚本幂等；生产交给迁移工具 |
| `mybatis-plus.configuration.log-impl` | `Slf4jImpl` | 原为 `StdOutImpl`，SQL 直灌 stdout |

Temporal server 地址由 SDK 默认值决定（`localhost:7233`），没有额外配置项。

## 6. 关键实现说明

**工作流实例不是 Spring bean。** `OrderWorkflowImpl` 只能由 Temporal 运行时创建，Spring 容器里没有任何 `OrderWorkflow` bean。所以在活动里注入 `PaymentClient`、在控制器里用 `WorkflowClient.newWorkflowStub(...)` 拿代理，是唯一的两种协作方式。

**活动重试必须设上限。** 不给 `RetryOptions` 时 Temporal 默认**无限重试**（`maximumAttempts = 0`），支付被拒会一直重试，工作流永远走不到退款分支。这里设 `maximumAttempts = 2`。

**`Workflow.await` 的返回值不能丢。** 原代码写了超时却直接 `promise.get()`，超时后 promise 永远不会完成，工作流挂死。现在按返回值区分 `RISK_REJECTED` 与 `RISK_TIMEOUT`。

**HTTP 层不能同步等结果。** 工作流会停在等信号的 30 分钟里，原来的 `getResult()` 会把 Tomcat 工作线程钉死。现在启动即返回 `workflowId`，状态靠 query 拿。

**查询名的默认值是方法名。** `@QueryMethod` 不写 `name` 时注册的查询名是 `getStatus`，而 HTTP 层调的是 `stub.query("status", ...)`，线上必报 `Unknown query type: status`。已在注解上显式写 `name = "status"`。

## 7. 测试

```bash
# 单元：35 条，不需要 Temporal server、不需要数据库，行覆盖 151/151 = 100%
mvn -B -ntp -pl asura-temporal -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成：5 条，Testcontainers 起 mysql:8.4（Temporal 客户端用 @MockitoBean 替掉）
mvn -B -ntp -pl asura-temporal -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 跑完必须清掉测试容器（只清 testcontainers 标签，别动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `PaymentClientTest` | 5 | 纯单元 | 扣款成功、订单号标记失败、空订单号、阈值边界放行、大额风控通过与拒绝 |
| `OrderActivityImplTest` | 4 | 纯单元 | 支付成功返回值、网关异常透传、订单号校验（空白 / null）、退款幂等 |
| `OrderWorkflowTest` | 5 | 进程内工作流 | 小额直付、支付失败→退款确认→`REFUND_INITIATED`、退款被拒、大额风控拒绝、大额风控通过后支付成功 |
| `OrderControllerTest` | 7 | 纯单元 | 参数校验 4 条 + 成功路径 3 条（数字金额、字符串金额去空格、缺省 0） |
| `OrderServiceTest` / `OrderQueryControllerTest` / `SignalQueryControllerTest` | — | 纯单元 | 只 SET 需要的列、`reason` 不传就不进 SQL、信号与查询参数的默认值 |
| `TemporalConfigTest` | 1 | 纯单元 | `serviceStubs` + `workflowClient` 能建出来（只建通道、不发请求） |
| `AsuraTemporalApplicationTest` | 3 | 纯单元 | `main` 注册工作流 + 活动并 `start` 工厂（构造 `SpringApplication`/`WorkerFactory` 的 mock）、`@MapperScan` 包名、可实例化 |
| `OrderApiIT` | 5 | 集成（真实 MySQL） | 下单落库 + 启动工作流（校验 `workflowId`/任务队列）、数字 `orderId`、字符串金额、非法金额 400 不启动流程、查不存在订单返回空 |

工作流测试用 Temporal 官方的 `TestWorkflowEnvironment`（`io.temporal:temporal-testing`）：它在同一个 JVM 里跑一个内存版服务端，信号、查询、活动重试都是真实语义，**不需要起 docker、不需要 7233 端口**，所以放在 `*Test` 而不是 `*IT`。

`OrderApiIT` 必须落在真库上：`OrderService` 用 `UpdateWrapper` 手写列名、实体上还有 `@TableField("`status`")` 这种带反引号的写法，参数名错一个字母，mock 单测全绿而真库 500。Temporal 客户端在 IT 里用 `@MockitoBean` 换掉——这里只验"落库 + 启动工作流"两步，工作流语义交给 `OrderWorkflowTest`。

## 8. 踩过的坑

- **`@Component` 漏在活动实现上，上下文直接起不来**：启动类 `@Autowired OrderActivityImpl` 找不到 bean，报 `UnsatisfiedDependencyException`，但报错栈指向的是控制器/SQL 初始化，容易看错方向。
- **`@MapperScan` 的包名写错不会立刻报错**：原来写的是作者旧项目包 `com.spring.boot.temporal`，扫描结果为空，Mapper 一个都没注册，只有真正注入时才炸。
- **`schema.sql` 曾经既写 MySQL 专有语法又对着 H2 跑**：`ON UPDATE CURRENT_TIMESTAMP` 在 H2 直接语法错误，`DATETIME` 在 H2 2.x 也被移除。现在统一按 MySQL 写，开发/测试都用真库，这类"两边都不认"的写法不会再出现。
- **`DROP TABLE IF EXISTS` + 内存库 = 隐藏炸弹**：H2 每次进程启动都是新库，删了重建没人发现；换成真实库后，这行会在每次启动把订单全清掉。改成 `CREATE TABLE IF NOT EXISTS` 并把索引写进建表语句（否则重复执行报 `Duplicate key name`）后才敢开 `spring.sql.init.mode=always`。
- **`Thread.sleep(1000)` 在活动里不违反确定性约束**，但会让每条路径固定慢一秒；原来那行只是"模拟网络延迟"，没有信息量，已删。
- **`Math.random()` 决定支付成败**会让测试无法断言——同一个订单号跑两次结果不同。改成由订单号决定（含 `fail` 即失败）。
- **Temporal 1.41.1 的 `temporal-testing` 需要和 `temporal-sdk` 版本严格一致**，且 `asura-bom` 原本只管理了 `temporal-sdk`，漏管 `temporal-testing` 会导致 "dependency version is missing"。
