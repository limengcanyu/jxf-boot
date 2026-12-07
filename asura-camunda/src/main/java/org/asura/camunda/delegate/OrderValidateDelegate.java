package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

/**
 * 消息启动流程后的数据校验。校验不通过抛 BpmnError，由流程的错误事件结束实例，
 * 而不是让一个"半截"流程挂在系统里等人工清理。
 */
@Component("orderValidate")
public class OrderValidateDelegate implements JavaDelegate {

    @Override
    public void execute(DelegateExecution execution) {
        Object orderId = execution.getVariable("orderId");
        if (orderId == null || String.valueOf(orderId).isBlank()) {
            throw new BpmnError("INVALID_ORDER", "订单号缺失");
        }
        execution.setVariable("validated", true);
    }
}
