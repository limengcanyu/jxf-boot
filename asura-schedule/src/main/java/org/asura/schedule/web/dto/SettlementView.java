package org.asura.schedule.web.dto;

import org.asura.schedule.domain.SettlementRecord;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 结算单视图。
 */
public record SettlementView(String id,
                             String orderNo,
                             BigDecimal amount,
                             String status,
                             int attempts,
                             String lastError,
                             Instant updatedAt) {

    public static SettlementView from(SettlementRecord record) {
        return new SettlementView(record.id(), record.orderNo(), record.amount(),
                record.status().name(), record.attempts(), record.lastError(), record.updatedAt());
    }
}