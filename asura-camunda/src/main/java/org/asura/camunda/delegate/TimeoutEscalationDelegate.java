package org.asura.camunda.delegate;

import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 审批超时升级：BPMN 里的定时边界事件触发后调用。
 * 记录升级标记，后续审计可以按 escalated=true 捞出所有超时单。
 */
@Component("timeoutEscalation")
public class TimeoutEscalationDelegate implements JavaDelegate {

    private static final Logger log = LoggerFactory.getLogger(TimeoutEscalationDelegate.class);

    @Override
    public void execute(DelegateExecution execution) {
        execution.setVariable("escalated", true);
        log.warn("审批超时，已升级 businessKey={} activity={}",
                execution.getBusinessKey(), execution.getCurrentActivityId());
    }
}
