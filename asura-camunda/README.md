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
java -jar asura-camunda/target/asura-camunda-1.3.0-SNAPSHOT.jar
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

**消息关联失败翻译成业务异常。** `correlateMessage` 找不到匹配的流程实例时抛 `MismatchingMessageCorrelationException`，`ProcessInstanceService` 把它转成 `BizException`，前端拿到的是可读的 4xx，而不是 500 加一串引擎堆栈。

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

`application-dev.yml`：MySQL（`jdbc:mysql://127.0.0.1:3306/asura_camunda?createDatabaseIfNotExist=true`，账号 `${DB_USERNAME:root}` / `${DB_PASSWORD:PassW0rd321}`）、`camunda.bpm.database.type: mysql` + `schema-update: true`（引擎自动建 `ACT_*` 表）、JPA `ddl-auto: create-drop`、启动时执行 `db/security-schema.sql` 与 `db/security-data.sql`（`INSERT IGNORE`，重复启动幂等）、`management.endpoints.web.exposure.include: health,info,metrics`。

`application-prod.yml` 同为 MySQL，但 `schema-update: false`、`sql.init.mode: never`、`ddl-auto: validate`——建表交给迁移脚本，启动只校验。

## 7. 测试

```bash
# 单元测试（109 条，行覆盖 576/576 = 100%）
mvn -pl asura-camunda -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试（3 个类 16 条，Testcontainers 起 MySQL 8.4）
mvn -pl asura-camunda -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

集成测试靠 Testcontainers 自己起 `mysql:8.4`，不需要本机 MySQL；跑完记得清理容器（只清 Testcontainers 标签，不动自己的库）：

```bash
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

3 个类 16 条，都是**行为测试**——断言"流程走完没、单据状态对不对"，不是"上下文能启动"：

- `LeaveApprovalFlowIT`（5 条）：请假 2 天经理通过后结束且单据 `APPROVED`；请假 5 天经理通过后还要总监；经理驳回直接 `REJECTED`；通知下游失败时 `BpmnError` 落到错误边界、流程正常收尾而不是卡在作业重试；同一 `businessKey` 重复提交幂等返回首个实例。
- `OrderProcessIT`（2 条）：订单消息启动后并行网关同时生成仓库与财务两个任务、全部完成实例结束；同一订单重复投递消息幂等。
- `HttpApiIT`（9 条）：HTTP 契约——Basic 认证、发起/审批/查询、错误码与状态码。

> 引擎"表是否存在"的探测带 JVM 级缓存，同一 JVM 连第二个库会误判已建表。故本模块 surefire 配了 `reuseForks=false`，每个 IT 类独立 fork、各起一个容器与库。

## 8. 踩过的坑

**① 端口曾是 8080，和一堆示例模块撞。** 本模块在 4.1/4.2 批只做了包结构调整，端口没动，一直是全仓唯一还占 8080 的启动模块之一。现已改为 **8186**。

**② 这份 README 曾经整篇和代码对不上。** 旧版本 310 行，里面的包名 `com.example.camundademo`、类名 `CamundaDemoApplication` / `WorkflowController` / `IWorkflowService`、接口路径 `/workflow/instances/leave/start`、请求体的 `leaveType` / `startDate` / `phone` / `urgency`、启动命令 `./mvnw`（仓库里根本没有 `mvnw`）——全是模板内容，照它一行都跑不通。现按真实代码重写；如果在别处看到 `/workflow/...` 这类路径，那是旧文档的残留。

**③ 账号不是 `admin/admin`。** Webapp 登录用的是业务库 `users` 表里的四个账号，密码统一 `pass123`。旧文档写 `admin/admin`，照它登录会一直失败。

**④ 那 4 条 BCrypt 密文原本和注释里的 `pass123` 对不上，谁登录都进不去。** 库里存的是 `$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy`（常见示例值，对应口令并不是 `pass123`），而 `SecurityConfig` 用的是裸 `BCryptPasswordEncoder`——它不剥 `{bcrypt}` 前缀，会把 `{bcrypt}$2a$...` 整串当密文比对。两个错误叠在一起，表现是"密码怎么试都是 401/302"。现在编码器换成 `PasswordEncoderFactories.createDelegatingPasswordEncoder()`（认 `{id}` 前缀，将来换算法只改数据不动代码），密文换成 `pass123` 的真实 hash，注释与数据一致。

**⑤ 错误响应一度全变成 302 跳登录页。** `/error` 之前要求认证，而容器会把 401/404 通过 `sendError` 转成 ERROR dispatch 再进一次 `/error`，于是"没带凭据""路径不存在"都被改写成 302 → `/login`，curl 拿到 302 极易当成成功。修法：web 链放开 `/error`，api 链显式指定 `BasicAuthenticationEntryPoint`（`realmName` 是必填项，漏了启动直接报 `realmName must be specified`）。

**⑥ 少传必填参数曾被报成"系统繁忙"。** `MissingServletRequestParameterException` 落到 `Exception` 兜底，返回 500 + `WF-500-001 系统繁忙，请稍后重试`，调用方会去查服务端日志，实际是自己少传了个参数。现在补了两个 handler：缺参、参数类型不匹配统一按 400 + `WF-400-001` 返回具体参数名。

**⑦ `history-level` 不要随手改小。** 改成 `audit` 后 `/api/history/instances/{id}/activities` 还能用，但变量级的明细会消失——排查"这个节点为什么没走到"时就没有依据了。要省空间，先把 `full` 用到真出问题。

**⑧ 包移走了，`@RestControllerAdvice(basePackages = ...)` 必须跟着改。** 这个注解按包名限定 advice
的生效范围，包改名后不改它既不会编译报错、也不会启动失败，只是异常处理静默失效——接口开始返回
Spring 默认错误体，排查时容易误以为是新包的问题。

**⑨ MySQL 下 Camunda 的 schema 探测会串库。** MySQL 元数据里 schema 为 null、库名在 catalog；`camunda.bpm.database.schema` 不显式指定时，引擎查 `ACT_GE_PROPERTY` 可能扫到同实例的其它库，误判"表已存在"而跳过建表，启动报 `Table 'xxx.ACT_GE_PROPERTY' doesn't exist`。解法：把 `camunda.bpm.database.schema` 设成当前库名（本模块在 `application-dev.yml` 与 IT 基类里都这么配）。

**⑩ JPA 的 `ddl-auto: create-drop` 只清业务表。** `ACT_*` 由 Camunda 自己的 schema 管理，重启后历史与运行实例仍在；想彻底重来要连库一起删（`DROP DATABASE asura_camunda`）。