package org.asura.flowable.delegate;

import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 归档节点的业务动作。
 *
 * <p>用 {@code delegateExpression="${leaveArchiveDelegate}"} 绑定到 BPMN 的 serviceTask。
 * 生产环境里这里通常是写业务库、发 MQ、调下游接口——正因为要复用 Spring 的事务和连接池，
 * 才必须写成 Spring Bean，而不是 BPMN 里的 script/groovy（那类脚本还要求额外引入脚本引擎，
 * 打包时常被漏掉，一跑到结束节点就报 "Can't find scripting engine for groovy"）。
 */
@Component("leaveArchiveDelegate")
public class LeaveArchiveDelegate implements JavaDelegate {

    private static final Logger log = LoggerFactory.getLogger(LeaveArchiveDelegate.class);

    @Override
    public void execute(DelegateExecution execution) {
        // 不要直接 (String) 强转：发起时 variables 里的 applicant 可能是数字或对象，
        // 强转会在归档节点抛 ClassCastException，审批最后一步 500。
        Object rawApplicant = execution.getVariable("applicant");
        String applicant = rawApplicant == null ? null : String.valueOf(rawApplicant);
        String businessKey = execution.getProcessInstanceBusinessKey();
        log.info("归档请假记录: businessKey={}, applicant={}, processInstanceId={}",
                businessKey, applicant, execution.getProcessInstanceId());
        execution.setVariable("archived", true);
    }
}