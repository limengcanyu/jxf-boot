package org.asura.flowable.delegate;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.ExecutionListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 流程结束时的回调。
 *
 * <p>通过 {@code <flowable:executionListener delegateExpression="${leaveResultListener}"/>}
 * 挂在两个 endEvent 上。真实项目里这里适合做"流程结束后通知业务方"——
 * 发 MQ、回写业务单据状态、调 webhook。
 */
@Component("leaveResultListener")
public class LeaveResultListener implements ExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(LeaveResultListener.class);

    @Override
    public void notify(DelegateExecution execution) {
        Object approved = execution.getVariable("approved");
        log.info("流程结束: businessKey={}, approved={}, activityId={}",
                execution.getProcessInstanceBusinessKey(), approved, execution.getCurrentActivityId());
    }
}