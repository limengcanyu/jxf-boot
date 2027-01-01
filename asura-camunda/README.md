# asura-camunda

审批流：业务单据 + 流程引擎，两条真实流程（请假审批、订单履约）配一套 REST。

## 1. 这个模块解决什么问题

"提交一个单子，按规则走几级审批，驳回要能停、超时要能升级、每一步留下痕迹"——这类需求手写状态机会越写越烂：加签、转办、回退、超时升级、历史轨迹，每加一个都要改表结构和分支判断。

Camunda 把这些交给 BPMN：流程怎么走写在图里，Java 只处理"节点上要干的业务事"。本模块演示四件在生产里绕不开的事：

- **业务表与流程实例的双写**在同一个事务里，不出现"单子建了、流程没起"；
- **提交幂等**：同一个 `businessKey` 重复提交返回首个实例，不起两个流程；
- **下游通知失败不能卡死流程**：用 `BpmnError` 落到错误边界，而不是让作业无限重试；
- **引擎级审计**：任务创建/完成的日志与 Micrometer 计数，按流程实例可串起来查。

## 2. 运行

端口 **8186**。默认 `dev` profile 连**本机真实 MySQL 8**（库名 `asura_camunda`，首次启动自动建库建表），需要先有可用的 MySQL 实例；容器化起库：

```bash
docker run -d --name asura-mysql -p 3306:3306 \
  -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

```bash
# 第一次先装依赖
mvn -pl asura-camunda -am install -DskipTests

# 开发态启动
mvn -pl asura-camunda spring-boot:run

# 或打包后启动
mvn -pl asura-camunda -am clean package
java -jar asura-camunda/target/asura-camunda-1.6.11-SNAPSHOT.jar
```

示例账号在 `src/main/resources/db/security-data.sql`，四个用户 **admin / manager / director / worker**，密码统一 **`pass123`**（BCrypt）。`admin` 额外有 `ROLE_WORKFLOW_ADMIN`。

三个入口：

- API：`http://localhost:8186/api/...`
- Camunda Webapp：`http://localhost:8186/camunda`

## 3. 接口

五组，全部返回 `ApiResponse<T>`：

| 组 | 路径 | 说明 |
| --- | --- | --- |
| 流程定义 | `GET /api/definitions`、`GET /api/definitions/{key}/latest`、`PUT /api/definitions/{id}/suspend`、`PUT /api/definitions/{id}/activate`、`POST /api/definitions/deploy`、`DELETE /api/definitions/deployments/{deploymentId}` | 列表、取最新版本、挂起/激活、按 BPMN 字符串部署、撤销部署 |
| 流程实例 | `POST /api/instances`、`GET /api/instances`、`GET /api/instances/{id}`、`GET /api/instances/{id}/variables`、`PUT /api/instances/{id}/suspend`、`PUT /api/instances/{id}/activate`、`DELETE /api/instances/{id}`、`POST /api/instances/messages/{name}/start`、`POST /api/instances/messages/{name}`、`POST /api/instances/signals/{name}` | 启动、分页查询、变量、挂起/激活、删除、消息启动、消息关联、广播信号 |
| 任务 | `GET /api/tasks`、`GET /api/tasks/{taskId}/variables`、`POST /api/tasks/{taskId}/claim?userId=`、`/unclaim`、`/delegate?userId=`、`/resolve`、`/complete` | 待办列表（`assignee` / `candidateUser` / `candidateGroup` / `processDefinitionKey` / `processInstanceId`，配 `page`/`size`）、认领、释放、转办、解决、完成 |
| 历史 | `GET /api/history/instances/{id}/activities`、`/instances/{id}/tasks`、`/statistics/duration` | 活动轨迹、历史任务、耗时统计 |
| 业务入口 | `POST /api/leave`、`GET /api/leave/{businessKey}` | 提交请假单（同时启动流程）、按业务号查单据状态 |

提交请假单：

```bash
curl -s -X POST localhost:8186/api/leave \
  -H 'Content-Type: application/json' \
  -d '{"businessKey":"LV-1001","applicant":"张三","leaveDays":5,"reason":"年假"}'
```

`leaveDays` 决定分支：`> 3` 天在经理审批后还要走总监。返回体里的 `idempotent` 说明这次是新建还是命中了已有单据。

### 流程实际怎么走

`leave-approval.bpmn`（key `leaveApproval`）四个节点，前三个是用户任务：

1. **确认申请**（`submit-task`，`assignee = ${applicant}`）——申请人自己核对，不是审批环节，所以按 `assignee=张三` 查得到，按 `candidateGroup` 查不到；
2. **经理审批**（`manager-approve`，`candidateGroups = managers`）——候选组形式，用 `?candidateGroup=managers` 查，要先 `claim` 才能 `complete`；
3. **总监审批**（`director-approve`，`candidateGroups = directors`）——只在 `leaveDays > 3` 时进入。

「经理审批」挂着 24 小时定时边界事件（`timer-manager-timeout`），超时走 `timeout-escalation` 升级，不会让单子永远躺在待办里。

`order-process.bpmn`（key `orderProcess`）走并行网关：`仓库备货`（`warehouse`）与 `财务审核`（`finance`）同时生成，两边都完成实例才结束。

任务创建时 `TaskAssignmentListener` 兜底补 `dueDate`（+2 天）与优先级 50，BPMN 里没写到期时间也不会出现无期限待办。

## 4. 类与约定

| 包 | 内容 |
| --- | --- |
| `controller/` | 5 个 controller，只做参数接收、分页归一（`size` 上限 100）与结果包装 |
| `dto/` | `ApiResponse`、`PageResult` 与各类 View / Request（`LeaveSubmitRequest`、`CompleteTaskRequest`…） |
| `process/` | `ProcessDefinitionService` / `ProcessInstanceService` / `WorkflowTaskService` / `HistoryQueryService`，引擎操作都收在这层 |
| `domain/` | `LeaveRequest` 实体、`LeaveRequestRepository`、`LeaveRequestService`（提交、结单、按业务号查） |
| `delegate/` | `ApprovalNotifyDelegate`、`OrderValidateDelegate`、`TimeoutEscalationDelegate`——挂在 BPMN 节点上的业务动作 |
| `listener/` | `TaskAssignmentListener`（分配规则）、`LeaveStatusListener`（流程结束回写单据状态） |
| `config/` | `SecurityConfig`（账号来自业务库 `users`/`authorities`）、`CamundaAuditPlugin`（引擎级审计） |
| `exception/` | `GlobalExceptionHandler`、`BizException` |
| `dto/` | `PageResult`、`ApiResponse` 等出入参与通用值对象；`ErrorCode` 放在模块根，异常与错误码同处看得见 |

约定：

- **引擎对象不出接口**。`ProcessInstance`、`Task`、`HistoricActivityInstance` 一律转成 `ProcessInstanceView` / `TaskView` / `ActivityView` 再返回——直接序列化引擎类型会把一大坨内部字段漏给调用方，且升级引擎版本就改契约。
- 流程 key 写成常量，`LeaveRequestService.PROCESS_KEY = "leaveApproval"`，不散落在各处字符串里。
- 业务状态（`APPROVED` / `REJECTED`）由流程监听器回写，不由 controller 决定。

## 5. 关键实现说明

**提交是幂等的，靠 `businessKey` 去重。** `LeaveRequestService.submit` 先按业务号查，命中就返回已有单据与首个 `processInstanceId`，`idempotent=true`；没命中才建单并启流程。少了这一步，前端重试或消息重投就会起两个流程，待办里出现两条一样的单子。

**建单和启流程在同一个 `@Transactional` 里。** 建单成功、`runtimeService.startProcessInstanceByKey` 失败时整体回滚，不留下"有单子但没流程"的死数据——这种数据人工修起来比报错麻烦得多。

**下游通知失败用 `BpmnError` 落到错误边界。** 通知类 delegate 抛 `BpmnError` 而不是普通异常：普通异常会被当成"作业失败"，引擎按退避策略反复重试，流程卡在同一个节点上；落到边界事件则由 BPMN 里的补偿路径收尾。`LeaveApprovalFlowIT` 里有一条专门钉这个行为。

**审计插件是"追加"不是"替换"。** `CamundaAuditPlugin` 通过 `customHistoryEventHandlers` 挂自己的 handler；如果直接 `setHistoryEventHandler`，引擎默认的 DB 历史处理器就被顶掉了，`/api/history/*` 立刻查不到东西。插件同时打 Micrometer 计数器，任务完成量与耗时能直接进 Prometheus。

**`deployment-aware: true`。** 多实例部署时必须开，否则 A 实例会去抢 B 实例部署的作业，表现为"任务莫名被别的节点执行"。

**消息关联失败翻译成业务异常。** `correlateMessage` 调 `correlateWithResult()`，引擎抛的 `MismatchingMessageCorrelationException` 有两种语义，`ProcessInstanceService` 分开翻译：一条都没匹配 → 404 `INSTANCE_NOT_FOUND`；匹配到多条（同一 `businessKey` 有多个等消息的实例）→ 409 `MESSAGE_CORRELATION_AMBIGUOUS`，提示调用方先收敛业务号。原来两种情况都落到兜底 500，调用方只能看日志猜。

**待办列表里的流程定义 key 是批量查出来的，不是 `processDefinitionId` 改个名。** `Task` 上只有 `processDefinitionId`
（`leaveApproval:3:0f7c1a`），没有 key。之前直接把它塞进 `TaskView.processDefinitionKey`，接口返回的"key"带着版本号和主键，
拿它去查定义、按 key 过滤都命中不了；现在按实例 id 一批 `processDefinitionIdIn(...)` 取回真 key，和 `businessKey` 的批量补齐走同一个套路。

**管理动作先确认目标还在。** 引擎的 `suspendProcessInstanceById` / `deleteProcessInstance`、
`repositoryService.suspendProcessDefinitionById` / `deleteDeployment` 对不存在的 id **不报错、静默成功**：
接口返回 200，调用方以为挂起/删除了，实际一条记录没动。现在实例类动作先走 `requireRunning`（404 `WF-404-002`），
定义与部署类动作先走 `requireDefinition` / `requireDeployment`（404 `WF-404-001`）。

## 6. 配置项

`application.yml`（各环境共享）：

| 键 | 值 | 说明 |
| --- | --- | --- |
| `server.port` | `8186` | 本模块端口 |
| `spring.profiles.active` | `dev` | 默认连本机 MySQL |
| `camunda.bpm.history-level` | `full` | 审计要完整历史；只要节点不留明细可改 `audit`，数据量差一个量级 |
| `camunda.bpm.authorization.enabled` | `false` | 审批人由 BPMN 与监听器决定，不用引擎自带授权 |
| `camunda.bpm.job-execution.deployment-aware` | `true` | 多实例部署必须开 |
| `camunda.bpm.job-execution.core-pool-size` / `max-pool-size` / `queue-capacity` | `4` / `16` / `256` | 作业执行器线程与队列 |
| `camunda.bpm.job-execution.lock-time-in-millis` | `300000` | 作业锁 5 分钟，节点崩溃后由其他实例接管 |
| `camunda.bpm.auto-deployment.resource-patterns` | `classpath*:/processes/**/*.bpmn` | 启动时自动部署 BPMN |

`spring.datasource.hikari.transaction-isolation: TRANSACTION_READ_COMMITTED` 是**必须**的，不是调优：Camunda 7.24 起对隔离级别做硬校验（`ENGINE-12019`），MySQL 默认的 `REPEATABLE_READ` 会让引擎直接拒绝启动。引擎本身也只在 `READ_COMMITTED` 下才保证它那套乐观锁语义，所以这里改隔离级别，而不是用 `skipIsolationLevelCheck` 把校验绕过去。

`application-dev.yml`：MySQL（`jdbc:mysql://127.0.0.1:3306/asura_camunda?createDatabaseIfNotExist=true`，账号 `${DB_USERNAME:root}` / `${DB_PASSWORD:PassW0rd321}`）、`camunda.bpm.database.type: mysql` + `schema-update: true`（引擎自动建 `ACT_*` 表；7.21→7.24 的增量列也由它 ALTER）、`database.schema-name: asura_camunda` + `database.table-prefix: asura_camunda.`（把表存在性探测钉在本库，见坑 ⑨）、JPA `ddl-auto: create-drop`、启动时执行 `db/security-schema.sql` 与 `db/security-data.sql`（`INSERT IGNORE`，重复启动幂等）、`management.endpoints.web.exposure.include: health,info,metrics`。

`application-prod.yml` 同为 MySQL，但 `schema-update: false`、`sql.init.mode: never`、`ddl-auto: validate`——建表交给迁移脚本，启动只校验。

## 7. 测试

```bash
# 单元测试 154 条（行覆盖 660/660 = 100%，分支 237/237 = 100%，方法 191/191）；
PIT 变异 **271/276 = 98.2%**（5 条等价已登记），已进 `scripts/mutation-check.sh` 白名单
mvn -pl asura-camunda -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 26 条（3 个类，Testcontainers 起 MySQL 8.4）
# IT 由 failsafe 跑，必须在 integration profile 下 verify；-am 会把兄弟模块的 IT 一起带起来，先 install 再单跑更省时
mvn -pl asura-camunda -am -DskipTests install
mvn -pl asura-camunda -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=false verify -Pcoverage,integration
```

集成测试靠 Testcontainers 自己起 `mysql:8.4`，不需要本机 MySQL；跑完记得清理容器（只清 Testcontainers 标签，不动自己的库）：

```bash
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

3 个类 26 条，都是**行为测试**——断言"流程走完没、单据状态对不对"，不是"上下文能启动"：

- `LeaveApprovalFlowIT`（5 条）：请假 2 天经理通过后结束且单据 `APPROVED`；请假 5 天经理通过后还要总监；经理驳回直接 `REJECTED`；通知下游失败时 `BpmnError` 落到错误边界、流程正常收尾而不是卡在作业重试；同一 `businessKey` 重复提交幂等返回首个实例。
- `OrderProcessIT`（2 条）：订单消息启动后并行网关同时生成仓库与财务两个任务、全部完成实例结束；同一订单重复投递消息幂等。
- `HttpApiIT`（19 条）：HTTP 契约——Basic 认证、发起/审批/查询、错误码与状态码，外挂"挂起不存在的实例/定义返回 404"两条，
  钉住"引擎对不存在的 id 静默成功"和"引擎异常文案翻译"这两个只在真引擎上才暴露的问题；
  另有三条专门验 **404/405/415 的形状**（响应体必须是 `{code,message,data}`，不能是 Boot 默认的
  `{timestamp,status,error,path}`）——只验状态码会漏掉"状态对、形状不对"。

> 三个 IT 类跑在同一个 JVM、共用一个容器一个库（`it_camunda`），每个类结束用 `@DirtiesContext(AFTER_CLASS)` 关掉上下文。原因有两条：一是 Camunda 的"表是否存在"探测不按库过滤，一容器多库时只有第一个上下文能建表，后两个类必挂 `Table 'it_camunda_xxx.ACT_GE_PROPERTY' doesn't exist`（`surefire` 上的 `reuseForks=false` 只影响单测，管不到 failsafe）；二是三个上下文同时挂着等于三套流程引擎 + 连接池 + 30 张 `ACT_*` 表，实测会把 MySQL 掐死（报 `Communications link failure`、后续 `Connection refused`）。

## 8. 踩过的坑

**① 端口曾是 8080，和一堆示例模块撞。** 本模块在 4.1/4.2 批只做了包结构调整，端口没动，一直是全仓唯一还占 8080 的启动模块之一。现已改为 **8186**。

**② 这份 README 曾经整篇和代码对不上。** 旧版本 310 行，里面的包名 `com.example.camundademo`、类名 `CamundaDemoApplication` / `WorkflowController` / `IWorkflowService`、接口路径 `/workflow/instances/leave/start`、请求体的 `leaveType` / `startDate` / `phone` / `urgency`、启动命令 `./mvnw`（仓库里根本没有 `mvnw`）——全是模板内容，照它一行都跑不通。现按真实代码重写；如果在别处看到 `/workflow/...` 这类路径，那是旧文档的残留。

**③ 账号不是 `admin/admin`。** Webapp 登录用的是业务库 `users` 表里的四个账号，密码统一 `pass123`。旧文档写 `admin/admin`，照它登录会一直失败。

**④ 那 4 条 BCrypt 密文原本和注释里的 `pass123` 对不上，谁登录都进不去。** 库里存的是 `$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy`（常见示例值，对应口令并不是 `pass123`），而 `SecurityConfig` 用的是裸 `BCryptPasswordEncoder`——它不剥 `{bcrypt}` 前缀，会把 `{bcrypt}$2a$...` 整串当密文比对。两个错误叠在一起，表现是"密码怎么试都是 401/302"。现在编码器换成 `PasswordEncoderFactories.createDelegatingPasswordEncoder()`（认 `{id}` 前缀，将来换算法只改数据不动代码），密文换成 `pass123` 的真实 hash，注释与数据一致。

**⑤ 错误响应一度全变成 302 跳登录页。** `/error` 之前要求认证，而容器会把 401/404 通过 `sendError` 转成 ERROR dispatch 再进一次 `/error`，于是"没带凭据""路径不存在"都被改写成 302 → `/login`，curl 拿到 302 极易当成成功。修法：web 链放开 `/error`，api 链显式指定 `BasicAuthenticationEntryPoint`（`realmName` 是必填项，漏了启动直接报 `realmName must be specified`）。

**⑥ 少传必填参数曾被报成"系统繁忙"。** `MissingServletRequestParameterException` 落到 `Exception` 兜底，返回 500 + `WF-500-001 系统繁忙，请稍后重试`，调用方会去查服务端日志，实际是自己少传了个参数。现在补了两个 handler：缺参、参数类型不匹配统一按 400 + `WF-400-001` 返回具体参数名。

**⑦ `history-level` 不要随手改小。** 改成 `audit` 后 `/api/history/instances/{id}/activities` 还能用，但变量级的明细会消失——排查"这个节点为什么没走到"时就没有依据了。要省空间，先把 `full` 用到真出问题。

**⑧ `@RestControllerAdvice(basePackages = ...)` 这个限定本身就是坑，已整条去掉。** 它按包名限定 advice
的生效范围：包改名后不改它既不报错也不失败，异常处理只是静默失效；更麻烦的是"路径不存在""方法不支持"
这两类请求在 handler 映射阶段就失败、没有 handler 实例，advice 压根匹配不上——**状态码是对的（404/405），
响应体却是 Boot 默认形状**，前端得写两套解析。现在 advice 全局生效 + `@Order(HIGHEST_PRECEDENCE)`，
所有失败响应（含 404/405/415）统一成 `{code,message,data}`。

**⑨ MySQL 下 Camunda 的 schema 探测会串库，而且属性名藏在 `schema-name`。** MySQL 元数据里 schema 为 null、库名在 catalog；不显式告诉引擎"表在哪个库"，它查 `ACT_GE_PROPERTY` 就不带库名过滤，同实例任意一个库有这张表，它就判定"已建、跳过 create"，转头在本库查，启动报 `Table 'xxx.ACT_GE_PROPERTY' doesn't exist`。两个坑叠在一起：① 属性名是 `camunda.bpm.database.schema-name`，写成 `camunda.bpm.database.schema` 绑定不上、静默忽略（这行配置曾经就是这么写的，等于没配）；② starter 要求 `table-prefix` 必须以 `schema.` 开头，只给 schema 不给前缀会直接抛 `When setting a schema the prefix has to be schema + '.'`。现在 `application-dev.yml` 与 IT 基类都是 `schema-name` + `table-prefix` 成对出现。

**⑪ 幂等判重不能用 `singleResult()`。** 启动流程时按 `businessKey` 查"是否已有运行实例"，原来用 `query.singleResult()`：库里一旦同一 `businessKey` 有两条运行实例（老数据、手工改库、历史 bug），引擎直接抛 `Query return 2 results instead of max 1`，被兜底成 500。改成 `list()` 取第一条、多于一条时 `log.warn`，`processDefinitionKey` 非空才下推过滤。顺带明确语义：幂等只覆盖**运行中**实例，已结束的同一业务号重新发起是合法场景，真正防重的是业务表唯一键。

**⑫ 消息关联失败原本全是 500。** `correlateMessage` 调 `correlateWithResult()`，两种失败都落到 `ProcessEngineException` 兜底：一条都没匹配上（该 404）和匹配到多条（该 409）在调用方看来一样。现在按异常消息分流——含 `more than one` → 409 `WF-409-004 MESSAGE_CORRELATION_AMBIGUOUS`，否则 → 404 `INSTANCE_NOT_FOUND`。

**⑬ 引擎异常文案和代码里写的对不上，导致"不存在"被报成 500。** `resolveEngineError` 原来按
`execution with id` + `does not exist`、`task` + `does not exist` 两个片段匹配，而 Camunda 7.21 实际抛出的是
`Cannot find task with id x`、`Cannot find execution with id x`、`Cannot find process definition with id x`
（从 `camunda-engine-7.21.0.jar` 的常量池里核过），三条全落空 → 一律 500「流程引擎处理失败」。
现在按真实文案匹配、统一转小写，旧片段写法保留作兼容；并在 IT 里用真引擎验证 404。

**⑭ 引擎对不存在的流程实例是静默成功。** `PUT /api/instances/no-such/suspend` 返回 200——`suspendProcessInstanceById`
查不到实例既不抛异常也不改任何东西。靠返回码判断的运维脚本会以为挂起成功。现在四个管理动作都先 `requireRunning`，
查不到直接 404。（这条是 IT 跑出来的：单元测试里 mock 的引擎不会"静默成功"，只有真引擎能暴露。）

**⑮ 并发重复提交的唯一键冲突曾经是 500。** `submit` 先 `findByBusinessKey` 判重，两个请求同时通过检查时，
第二个在建单处撞 `uk_leave_business_key`，异常落在 `DataIntegrityViolationException` 上，被兜底成"系统繁忙"——
用户会当失败重试，再撞一次；`ErrorCode.DUPLICATE_BUSINESS_KEY` 定义了却一直没人用。现在改成 `saveAndFlush`
把冲突提前到建单处炸，catch 后翻成 409 `WF-409-003`。

**⑯ 超大页码会把 `offset` 算成负数。** `(page - 1) * size` 是 int 乘法，`page=2_000_000_000, size=100` 直接溢出成负数，
引擎拿到负 `firstResult` 抛异常 → 500，其实只是页码填得离谱，该返回空页。控制器限了 `size ≤ 100` 但没限 `page`，
现在 `offset` 用 long 算完再夹到 `Integer.MAX_VALUE`。

**⑰ 404/405/415 三条出口原先全缺，其中 415 直接是 500。** advice 里只有业务异常与 `Exception` 兜底，
`HttpMediaTypeNotSupportedException`（`ServletException` 子类）落到兜底，`POST /api/tasks/x/complete`
带 `text/plain` 返回 **500「系统繁忙」**——调用方按服务故障重试，实际是自己 Content-Type 写错了。
另外两条（`NoResourceFoundException`、`HttpRequestMethodNotSupportedException`）因为缺 handler 实例，
落到 Boot 默认处理，状态码对、形状错。现在三条都显式接住：404 `WF-404-000`、405 `WF-405-001`、415 `WF-415-001`。

**⑩ JPA 的 `ddl-auto: create-drop` 只清业务表。** `ACT_*` 由 Camunda 自己的 schema 管理，重启后历史与运行实例仍在；想彻底重来要连库一起删（`DROP DATABASE asura_camunda`）。

**⑱ 待办/流程定义查询里的 LIKE 元字符没转义。** `?name=%` 原来返回全部流程定义（`total=2`），
`?name=_` 匹配任意单字——调用方以为按名字筛过了。`ProcessDefinitionService` 里补 `escapeLike`（`\` → `\\`、
`%` → `\%`、`_` → `\_`）并先 trim；MySQL 不写 `ESCAPE` 时默认转义符就是反斜杠，SQL 不用改。

**⑲ 签收人传空串会把任务签给"没人"，之后谁也签不动。** `POST /api/tasks/{id}/claim?userId=` 原来 200，
引擎把 `ASSIGNEE_` 写成 `''`：任务看起来"已签收"，真人再 claim 撞上"已被  签收"的 409（名字是两个空格的空串），
而 `GET /api/tasks?assignee=` 因为 blank 被跳过过滤，又查不回来——只能改库或 admin 手工 unclaim。
现在 `requireUserId` 先判空白拦成 400；已签收判定也跳过空白，历史脏数据的 `''` 当成未签收，不再把任务锁死。

**⑳ `userId` 超 255 是 MySQL 的 500，带前后空白则是"同一个人两个身份"。** 300 个字符时引擎把 SQL 打到
`ACT_RU_TASK.ASSIGNEE_`（`varchar(255)`），抛 `Data too long for column 'ASSIGNEE_'`，被兜底成
`WF-500-001 流程引擎处理失败`；`" liu "` 落库成 `' liu '`，按 `assignee=liu` 查自己是 0 条。
`claim`/`delegate` 共用 `requireUserId`（trim → 非空 → 长度 ≤ 255），分页过滤的 `assignee` 也先 trim，写读口径一致。

**㉑ BPMN 表达式引用的流程变量没传，是 500 而不是 400。** `POST /api/instances` 不带 `applicant` 时引擎抛
`Unknown property used in expression: ${applicant}`，落到 `ProcessEngineException` 兜底 → 500「流程引擎处理失败」，
调用方当服务端坏了去查日志。现在这条文案映射成 400 `WF-400-001`，响应体前缀「流程变量缺失或表达式无法求值」并带上变量名。
