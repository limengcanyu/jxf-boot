# API 测试指南

所有接口在 `http://localhost:8186/api` 下，走 HTTP Basic；账号在 `users` 表里（`admin` / `manager` / `director` / `worker`，密码 `pass123`）。响应统一为：

```json
{ "code": "OK", "message": "success", "data": {} }
```

先定义变量，后面命令直接复用：

```bash
BASE=http://localhost:8186/api
AUTH="admin:pass123"
```

## 1. 流程定义

```bash
# 分页列表（key / name 模糊，page 从 1 开始，size 上限 100）
curl -s -u "$AUTH" "$BASE/definitions?page=1&size=10"

# 某个 key 的最新版本
curl -s -u "$AUTH" "$BASE/definitions/leaveApproval/latest"

# 从 classpath 部署（需 WORKFLOW_ADMIN 角色）
curl -s -u "$AUTH" -X POST "$BASE/definitions/deploy?resource=processes/leave-approval.bpmn"

# 挂起 / 激活 / 删除部署
curl -s -u "$AUTH" -X PUT "$BASE/definitions/{definitionId}/suspend"
curl -s -u "$AUTH" -X PUT "$BASE/definitions/{definitionId}/activate"
curl -s -u "$AUTH" -X DELETE "$BASE/definitions/deployments/{deploymentId}?cascade=true"
```

## 2. 流程实例

```bash
# 启动：businessKey 相同则幂等返回首个实例
curl -s -u "$AUTH" -X POST "$BASE/instances" \
  -H 'Content-Type: application/json' \
  -d '{"processDefinitionKey":"leaveApproval","businessKey":"LEAVE-001","variables":{"applicant":"worker","leaveDays":2}}'

# 分页：active=true 运行中，false 已结束
curl -s -u "$AUTH" "$BASE/instances?definitionKey=leaveApproval&businessKey=LEAVE-001&active=true"

# 详情 / 变量
curl -s -u "$AUTH" "$BASE/instances/{instanceId}"
curl -s -u "$AUTH" "$BASE/instances/{instanceId}/variables"

# 挂起 / 激活 / 删除（reason 可省略，默认 manual-delete）
curl -s -u "$AUTH" -X PUT "$BASE/instances/{instanceId}/suspend"
curl -s -u "$AUTH" -X PUT "$BASE/instances/{instanceId}/activate"
curl -s -u "$AUTH" -X DELETE "$BASE/instances/{instanceId}?reason=误发起"

# 消息启动（对应 BPMN message start event）
curl -s -u "$AUTH" -X POST "$BASE/instances/messages/orderCreated/start?businessKey=ORD-001"

# 消息推进（如支付回调）
curl -s -u "$AUTH" -X POST "$BASE/instances/messages/paymentReceived?businessKey=ORD-001" \
  -H 'Content-Type: application/json' -d '{"paid":true}'

# 广播信号
curl -s -u "$AUTH" -X POST "$BASE/instances/signals/refresh" \
  -H 'Content-Type: application/json' -d '{"reason":"cache"}'
```

## 3. 任务

```bash
# 分页：assignee / candidateUser / candidateGroup / processDefinitionKey / processInstanceId
curl -s -u "$AUTH" "$BASE/tasks?assignee=manager&page=1&size=20"
curl -s -u "$AUTH" "$BASE/tasks?candidateGroup=managers"

# 变量
curl -s -u "$AUTH" "$BASE/tasks/{taskId}/variables"

# 签收 / 取消签收 / 转办 / 解决
curl -s -u "$AUTH" -X POST "$BASE/tasks/{taskId}/claim" -H 'Content-Type: application/json' -d '{"userId":"manager"}'
curl -s -u "$AUTH" -X POST "$BASE/tasks/{taskId}/unclaim"
curl -s -u "$AUTH" -X POST "$BASE/tasks/{taskId}/delegate" -H 'Content-Type: application/json' -d '{"userId":"director"}'
curl -s -u "$AUTH" -X POST "$BASE/tasks/{taskId}/resolve" -H 'Content-Type: application/json' -d '{"variables":{"approved":true}}'

# 完成（comment 最长 500 字；空串不写评论）
curl -s -u "$AUTH" -X POST "$BASE/tasks/{taskId}/complete" \
  -H 'Content-Type: application/json' \
  -d '{"variables":{"approved":true},"comment":"同意"}'
```

## 4. 历史

```bash
curl -s -u "$AUTH" "$BASE/history/instances/{instanceId}/activities"
curl -s -u "$AUTH" "$BASE/history/instances/{instanceId}/tasks"

# 平均时长（秒）：sampleSize 默认 100，范围 1~1000
curl -s -u "$AUTH" "$BASE/history/statistics/duration?definitionKey=leaveApproval&sampleSize=100"
```

## 5. 请假业务

```bash
curl -s -u "$AUTH" -X POST "$BASE/leave" \
  -H 'Content-Type: application/json' \
  -d '{"businessKey":"LEAVE-001","applicant":"worker","leaveDays":2,"reason":"看病"}'

curl -s -u "$AUTH" "$BASE/leave/LEAVE-001"
```

## 6. 错误码速查

| 状态 | code | 场景 |
| --- | --- | --- |
| 400 | `WF-400-001` | 缺参、参数类型不对、请求体不是合法 JSON、字段校验失败 |
| 401 | — | 未带 Basic 凭据（`WWW-Authenticate: Basic realm="asura-camunda"`） |
| 403 | — | 已认证但缺 `WORKFLOW_USER` / `WORKFLOW_ADMIN` 角色 |
| 404 | `WF-404-001` / `WF-404-002` | 流程定义 / 实例或任务不存在 |
| 409 | `WF-409-001` | 任务已被别人签收 |
| 409 | `WF-409-002` | 引擎乐观锁冲突，重试即可 |
| 500 | `WF-500-001` | 引擎异常或未预期异常（不回内部细节） |