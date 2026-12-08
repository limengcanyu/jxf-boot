package org.asura.schedule.web.dto;

import org.asura.schedule.domain.SettlementStatus;

import java.util.Map;

/**
 * 结算单汇总。轮询这个接口就能看出"积压有没有变多、DEAD 有没有涨"。
 */
public record SettlementSummaryView(Map<SettlementStatus, Long> counts, long total) {
}