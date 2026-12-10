package org.asura.temporal;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface OrderWorkflow {
    @WorkflowMethod
    String processOrder(String orderId, double amount);

    @SignalMethod
    void confirmRefund(boolean confirmed);

    @SignalMethod
    void approveRisk(boolean approved);

    // 查询名必须与 HTTP 层 stub.query("status", ...) 一致。
    // 默认取方法名 getStatus，而控制器传的是 status —— 原来线上查状态必 500（Unknown query type: status）
    @QueryMethod(name = "status")
    String getStatus();
}
