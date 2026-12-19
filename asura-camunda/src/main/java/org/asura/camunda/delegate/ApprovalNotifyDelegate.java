package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.BpmnError;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 审批结果通知（真实项目里换成邮件/IM/消息队列）。
 *
 * 生产要点：
 * 1. 通知失败不能把流程"卡死"，用 BpmnError 交给 BPMN 的错误边界事件兜底；
 * 2. 幂等：外部通知接口按 businessKey 去重，重试不会重复触达；
 * 3. 这里不打异常堆栈到业务日志里，只记录可检索的关键字段。
 */
@Component("approvalNotify")
public class ApprovalNotifyDelegate implements JavaDelegate {

    private static final Logger log = LoggerFactory.getLogger(ApprovalNotifyDelegate.class);

    @Override
    public void execute(DelegateExecution execution) {
        String businessKey = execution.getBusinessKey();
        Boolean approved = (Boolean) execution.getVariable("approved");
        log.info("发送审批结果通知 businessKey={} approved={}", businessKey, approved);

        // 演示错误边界：变量 notifyFail=true 时模拟下游不可用
        if (Boolean.TRUE.equals(execution.getVariable("notifyFail"))) {
            log.warn("通知下游失败，抛出 BpmnError 交由错误边界处理 businessKey={}", businessKey);
            throw new BpmnError("NOTIFY_FAILED", "通知下游失败");
        }
    }
}
