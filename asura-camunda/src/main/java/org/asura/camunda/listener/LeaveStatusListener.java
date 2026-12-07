package org.asura.camunda.listener;

import org.asura.camunda.domain.LeaveRequestService;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.ExecutionListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 流程结束回调业务状态。
 * 运行在引擎事务内：流程走到 end 与业务单置为 APPROVED/REJECTED 同提交、同回滚。
 */
@Component("leaveStatusListener")
public class LeaveStatusListener implements ExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(LeaveStatusListener.class);

    private final LeaveRequestService leaveRequestService;

    public LeaveStatusListener(LeaveRequestService leaveRequestService) {
        this.leaveRequestService = leaveRequestService;
    }

    @Override
    public void notify(DelegateExecution execution) {
        if (!ExecutionListener.EVENTNAME_END.equals(execution.getEventName())) {
            return;
        }
        String businessKey = execution.getBusinessKey();
        Boolean approved = (Boolean) execution.getVariable("approved");
        log.info("流程结束回调 businessKey={} approved={}", businessKey, approved);
        leaveRequestService.finish(businessKey, Boolean.TRUE.equals(approved));
    }
}
