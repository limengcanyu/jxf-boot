package org.asura.schedule.service.exception;

/**
 * 单笔结算失败（对账不平、通道拒绝等业务原因）。
 * <p>
 * 用异常而不是返回值表达失败，是为了让 {@code SettlementService} 的批处理可以逐条兜住：
 * 一条失败不该让整批回滚，也不该让这一轮的其余记录不再被处理。
 */
public class SettlementException extends RuntimeException {

    public SettlementException(String message) {
        super(message);
    }
}