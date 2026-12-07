package org.asura.camunda.listener;

import org.camunda.bpm.engine.delegate.DelegateTask;
import org.camunda.bpm.engine.delegate.TaskListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Date;

/**
 * 任务创建时的统一加工：设置到期时间、优先级。
 * 用 delegateExpression 注入 Spring Bean，避免 class 方式反射 new 出来丢失依赖注入。
 */
@Component("taskAssignmentListener")
public class TaskAssignmentListener implements TaskListener {

    /** 审批类任务默认给 2 天处理时间，超时由 BPMN 定时边界事件接管 */
    private static final Duration DEFAULT_DUE = Duration.ofDays(2);

    @Override
    public void notify(DelegateTask delegateTask) {
        if (!TaskListener.EVENTNAME_CREATE.equals(delegateTask.getEventName())) {
            return;
        }
        if (delegateTask.getDueDate() == null) {
            delegateTask.setDueDate(Date.from(java.time.Instant.now().plus(DEFAULT_DUE)));
        }
        if (delegateTask.getPriority() == 0) {
            delegateTask.setPriority(50);
        }
        delegateTask.setVariableLocal("assignedAt", java.time.Instant.now().toString());
    }
}
