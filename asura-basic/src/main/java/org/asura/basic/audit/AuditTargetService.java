package org.asura.basic.audit;

/** 被审计的示例服务，用来演示 {@link OperationalAudit} 挂在方法上的效果 */
public interface AuditTargetService {

    /** 正常新增，立刻返回 */
    String addRecord();

    /** 更新，立刻返回 */
    String updateRecord();

    /** 慢调用，用于触发"耗时超过 1000 毫秒"的告警 */
    String slowRecord();
}
