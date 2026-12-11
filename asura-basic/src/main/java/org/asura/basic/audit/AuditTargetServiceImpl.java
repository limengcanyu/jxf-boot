package org.asura.basic.audit;

import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 审计演示的实现。
 *
 * <p>原来的 {@code MysqlServiceImpl.addRecord()} 里有一句 {@code TimeUnit.SECONDS.sleep(3)}——
 * 每次点"新增"都要等三秒，只为了让"超过 3000 毫秒"那条告警能出现；
 * 而 {@code writeRecord} 根本没碰数据库。现在把"正常"和"慢调用"拆成两个方法，
 * 慢的那个睡 1200 毫秒（刚好越过 1000 毫秒阈值，测试跑得快）。
 */
@Service
public class AuditTargetServiceImpl implements AuditTargetService {

    @Override
    @OperationalAudit(name = "addRecord", type = OperationalType.ADD)
    public String addRecord() {
        return "success";
    }

    @Override
    @OperationalAudit(name = "updateRecord", type = OperationalType.UPDATE)
    public String updateRecord() {
        return "success";
    }

    @Override
    @OperationalAudit(name = "slowRecord", type = OperationalType.UPDATE)
    public String slowRecord() {
        try {
            TimeUnit.MILLISECONDS.sleep(1200);
        } catch (InterruptedException e) {
            // 原来只 e.printStackTrace()，中断标志被吞掉，上层永远不知道线程被要求停下
            Thread.currentThread().interrupt();
            throw new IllegalStateException("慢调用演示被中断", e);
        }
        return "slow but success";
    }
}
