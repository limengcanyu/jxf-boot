# asura-flowable

Flowable 8 流程引擎示例：一个可以完整跑通的请假审批流程（部门经理 → HR → 归档），
覆盖流程发起、待办查询、签收、审批、驳回分支、挂起/激活、终止、历史轨迹和流程图片。

这一模块的重点不是"演示 21 个引擎 API"，而是**教你按生产写法把 Flowable 接进 Spring Boot**：
业务动作写 Spring Bean 不写脚本、审批意见进 comment 表、实例结束后还能查、图片接口给出明确错误。

## 1. 目录结构

```
asura-flowable
├── src/main/java/org/asura/flowable
│   ├── AsuraFlowableApplication.java          启动类
│   ├── config
│   │   ├── FlowableConfig.java                引擎配置（字体，yml 做不到的部分）
│   │   └── FlowableProperties.java            asura.flowable.* 配置项
│   ├── domain
│   │   ├── ProcessStatus.java                 实例状态枚举（running/suspended/completed/terminated）
│   │   └── TaskAction.java                    审批动作（approve/reject）
│   ├── delegate
│   │   ├── LeaveArchiveDelegate.java          serviceTask：归档业务动作（JavaDelegate）
│   │   └── LeaveResultListener.java           结束节点回调（ExecutionListener）
│   ├── converter
│   │   └── WorkflowViewConverter.java         引擎对象 → 对外视图，顺手回查定义名/候选组
│   ├── service
│   │   ├── ProcessInstanceService.java        发起、查询、挂起、激活、终止、变量
│   │   ├── WorkflowTaskService.java           待办查询、签收、审批、委派、转办
│   │   ├── ProcessDefinitionService.java      定义查询、部署、挂起/激活
│   │   ├── ProcessHistoryService.java         已办任务、节点轨迹
│   │   ├── ProcessDiagramService.java         流程图片（定义图 / 实例实时图）
│   │   └── exception/                         业务异常，带错误码和 HTTP 状态
│   └── web
│       ├── ProcessInstanceController.java     /api/process-instances
│       ├── TaskController.java                /api/tasks
│       ├── ProcessDefinitionController.java   /api/process-definitions
│       ├── dto/                               请求体与视图（record）
│       └── exception/ApiExceptionHandler.java RFC 7807 统一错误体
└── src/main/resources
    ├── application.yml                        端口 8098、Flowable 通用配置
    ├── application-dev.yml                    本机真实 MySQL（仅 dev）
    └── processes/leave-approval.bpmn20.xml    请假审批流程（含 BPMNDiagram 图形信息）
```

## 2. 启动

```bash
# 在仓库根目录
mvn -pl asura-flowable -am -DskipTests=true package
java -jar asura-flowable/target/asura-flowable-1.3.0-SNAPSHOT.jar
```

- 端口 **8098**，默认 profile `dev` 连本机真实 MySQL（库名 `asura_flowable`，首次启动自动建库建 `ACT_*` 表）。没有可用实例时先起一个：

  ```bash
  docker run -d --name asura-mysql -p 3306:3306 \
    -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
  ```
- 启动时会自动部署 `classpath*:/processes/` 下的 BPMN，无需手工部署。
- 启动日志里 `流程图字体设置为 宋体` 表示字体可用；没有中文字体时会 WARN 并回退。

## 3. 接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| POST | `/api/process-instances` | 发起流程，返回 201 + Location |
| GET | `/api/process-instances/{id}` | 查实例（运行中/已结束都能查） |
| PUT | `/api/process-instances/{id}/suspend` | 挂起实例 |
| PUT | `/api/process-instances/{id}/activate` | 激活实例 |
| DELETE | `/api/process-instances/{id}?reason=` | 终止实例 |
| GET/PUT | `/api/process-instances/{id}/variables` | 查/改变量（结束后走历史表） |
| GET | `/api/process-instances/{id}/tasks` | 已办任务 + 审批意见 |
| GET | `/api/process-instances/{id}/activities` | 走过的节点轨迹 |
| GET | `/api/process-instances/{id}/diagram` | 实例实时图（PNG，高亮当前节点） |
| POST | `/api/tasks/query?page=&size=` | 待办分页查询 |
| GET | `/api/tasks/{id}` | 任务详情（候选组） |
| PUT | `/api/tasks/{id}/claim`、`/unclaim` | 签收 / 取消签收 |
| POST | `/api/tasks/{id}/complete` | 审批，`action` 取 `approve` / `reject` |
| PUT | `/api/tasks/{id}/delegate`、`/assign` | 委派 / 转办 |
| GET | `/api/process-definitions?key=` | 定义分页查询 |
| GET | `/api/process-definitions/{id}` | 定义详情 |
| POST | `/api/process-definitions` | 部署 BPMN（先解析再落库） |
| PUT | `/api/process-definitions/{id}/suspend`、`/activate` | 挂起/激活定义 |
| GET | `/api/process-definitions/{id}/diagram` | 定义图（PNG） |

错误统一是 RFC 7807（`application/problem+json`），业务错误码在 `code`，字段校验错误在 `errors`：

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "参数校验失败",
  "code": "INVALID_REQUEST",
  "errors": { "processDefinitionKey": "processDefinitionKey 不能为空" }
}
```

一次完整跑通的调用：

```bash
# 1. 发起
curl -sX POST localhost:8098/api/process-instances -H 'Content-Type: application/json' -d '{
  "processDefinitionKey":"leaveApproval","businessKey":"LEAVE-1","initiator":"alice",
  "variables":{"applicant":"alice","days":2}}'

# 2. 查部门经理待办
curl -sX POST 'localhost:8098/api/tasks/query?page=1&size=10' -H 'Content-Type: application/json' \
  -d '{"processInstanceId":"<上面返回的 id>","candidateGroup":"manager"}'

# 3. 签收 + 审批通过
curl -sX PUT 'localhost:8098/api/tasks/<taskId>/claim?assignee=alice'
curl -sX POST localhost:8098/api/tasks/<taskId>/complete -H 'Content-Type: application/json' \
  -d '{"action":"approve","comment":"同意"}'

# 4. 看轨迹和图片
curl -s localhost:8098/api/process-instances/<id>/activities
curl -s -o leave.png localhost:8098/api/process-instances/<id>/diagram
```

## 4. 容易踩的坑

1. **BPMN 里写脚本等于给自己埋雷。** 原示例在结束节点挂 `ScriptExecutionListener` + groovy，
   运行时报 `Can't find scripting engine for 'groovy'`——引擎依赖没进来，任何流程一走到结束节点就炸。
   正确做法是 `flowable:delegateExpression="${leaveArchiveDelegate}"` 绑到 Spring Bean，
   这样还能直接复用 Spring 的事务和连接池。
2. **结束节点没图形信息，图片接口必然 500。** 没有 `<bpmndi:BPMNDiagram>` 时，
   `ProcessDiagramGenerator` 抛 `NullPointerException: flowNodeGraphicInfo is null`。
   BPMN 里必须带 BPMN DI（本模块手写了坐标，可以直接照抄结构）。
3. **已完成实例查不到。** 只查 `runtimeService.createProcessInstanceQuery()` 的话，
   流程一结束就 404。必须先在运行时表查，查不到再落到 `historyService`。
4. **历史状态是小写字符串。** 数据库里存的是 `completed` / `cancelled` / `active` / `suspended`，
   人工 `deleteProcessInstance` 之后的状态是 `cancelled`，不是 `terminated`。
   直接拿 `"COMPLETED"` 去 switch 永远匹配不上，状态会一律显示成"运行中"。
5. **审批意见不在 `HistoricDetail` 里。** 用 `historyService.createHistoricDetailQuery()` 捞 comment 永远是空，
   意见要用 `taskService.getProcessInstanceComments(processInstanceId)` 查（`Comment.getTaskId()` 归位）。
6. **历史任务查询包含"仍在办的节点"。** `HistoricTaskInstanceQuery` 返回的不只是已办，
   断言"历史任务有几条"时要同时考虑当前待办。
7. **候选组不会自动出现在 `Task` 上。** `Task` 只有 assignee，候选人/候选组要
   `taskService.getIdentityLinksForTask(taskId)` 自己捞，且 `type` 必须是 `candidate`。
8. **不要手写 `process-definition-location-prefix`。** 写成 `classpath:/processes/` 会拼出
   `processes/.bpmn20.xml` 这种路径，启动直接 `FileNotFoundException`——默认值 `classpath*:/processes/` 已经够用。
9. **查到了任务不等于还能操作它，引擎抛的"对象不存在"必须自己翻成 404。** `requireTask` 与
   `taskService.complete/claim/assign/unclaim` 之间不是原子的：A 提交审批的同时 B 也提交（或管理员把实例终止了），
   B 那次查询还能查到任务，但引擎调用抛 `FlowableObjectNotFoundException`，原来直接落到 `Exception` 兜底 → 500，
   前端看到"系统内部错误"会重试，重试又 500。现在统一走 `runOnTask`：对象不存在 → 404 `TASK_NOT_FOUND`；
   其它 `FlowableException`（典型是实例被挂起后 `complete` 抛 `process instance is suspended`）→ 409
   `TASK_NOT_OPERABLE`。签收要单独区分：`FlowableTaskAlreadyClaimedException` 才是 409 "已被签收"，
   任务被删同样是 404——两者的堆栈很像，只看异常父类会把 404 误报成 409。
10. **流程变量名必须和网关条件对上。** 审批接口按 action 写 `approved`，BPMN 网关条件也得是
   `${approved == true}`；两边名字不一致时，引擎报 `Unknown property used in expression`，
   而且是在"完成上一步任务"时抛出，容易误判成任务接口的问题。

## 5. 测试

```bash
# 单元测试（120 条，无 Spring 上下文、秒级）
mvn -B -pl asura-flowable -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试（16 条，完整上下文 + Testcontainers MySQL 8.4，约 2 分钟）
# IT 归 failsafe 管，必须在 integration profile 下 verify 才会执行
mvn -B -pl asura-flowable -am -DskipTests install
mvn -B -pl asura-flowable -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=false verify -Pcoverage,integration

# 跑完清理测试容器（只清 Testcontainers 标签，不动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

单测行覆盖 **634/634 = 100%、分支 150/150 = 100%**。集成测试不需要本机 MySQL，Testcontainers 自己起库。
两个 IT 类**共用一个库 `it_flowable`**，每个类结束 `@DirtiesContext(AFTER_CLASS)` 关上下文：一类一库时
第二个类起来会再跑一遍建库与 schema 探测，加上两套 Flowable 引擎各 30 张 `ACT_*` 表、各一个连接池，
在这台还跑着其它容器的机器上实测会把 MySQL 掐掉（`Communications link failure` → `Connection refused`，
HTTP 用例每条卡 30 秒后 500）。`reuseForks=false` 只作用于 surefire（单测），管不到 failsafe 里的 IT，
不要拿它当隔离手段。

- `PageResultTest`（5 条）：分页换算、first/last、参数越界；`WorkflowViewConverterTest` 覆盖状态映射与 businessKey 回退。
- `TaskActionTest`（2 条）：动作码解析，未知码返回空。
- `FlowableProcessIT`（10 条）：全流程通过、经理驳回、意见落库、候选组、结束实例可查、
  人工终止、流程图片、挂起后不可发起、分页越界。断言落在业务结果上（轨迹、变量、状态），不是"没抛异常"。
- `ProcessApiIT`（6 条）：201 + Location、400 校验错误体、404 错误码、分页越界、图片 Content-Type。

流程是同步推进的（`flowable.async-executor-activate: false`），测试不需要 `Thread.sleep`。

## 6. 上生产前请自查

- `flowable.database-schema-update` 改成 `false`，表结构交给 Flyway/Liquibase 管。
- `application-dev.yml` 不要带进生产（里面是本机 root 账号与 `createDatabaseIfNotExist`）。
- 生产环境同样接 MySQL/PostgreSQL，但要给 `ACT_RU_*` / `ACT_HI_*` 表建立与查询条件匹配的索引。
- 待办查询涉及多条件组合时，确认查询走的是索引而不是全表扫描。
- 流程图片在容器里需要中文字体（`asura.flowable.diagram.font-family`），否则中文节点名画不出来。
- 生产上需要异步节点时打开 `async-executor-activate`，并配置 `flowable.process.async.executor.*`
  （集群下还要开 `global-acquire-lock-enabled`，避免多实例抢同一个作业）。
- 历史级别按审计要求设置（默认 `audit` 足够还原轨迹；要存变量修改明细才用 `full`）。