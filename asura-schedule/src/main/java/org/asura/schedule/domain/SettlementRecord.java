package org.asura.schedule.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 待结算的一笔订单。不可变：每次状态变化返回新实例，避免"某个线程改了一半"的脏数据。
 *
 * @param attempts 已尝试次数（含失败），达到上限转 {@link SettlementStatus#DEAD}
 */
public record SettlementRecord(String id,
                               String orderNo,
                               BigDecimal amount,
                               SettlementStatus status,
                               int attempts,
                               String lastError,
                               Instant updatedAt) {

    public SettlementRecord {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("结算金额必须为正数：" + amount);
        }
    }

    public SettlementRecord done() {
        return new SettlementRecord(id, orderNo, amount, SettlementStatus.DONE, attempts, null, Instant.now());
    }

    public SettlementRecord failed(String error, int maxRetry) {
        int next = attempts + 1;
        SettlementStatus nextStatus = next >= maxRetry ? SettlementStatus.DEAD : SettlementStatus.FAILED;
        return new SettlementRecord(id, orderNo, amount, nextStatus, next, error, Instant.now());
    }

    public boolean settled() {
        return status == SettlementStatus.DONE;
    }
}