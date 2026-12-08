package org.asura.schedule.domain;

/**
 * 一笔结算单的状态。
 * <p>
 * {@code FAILED} 与 {@code DEAD} 必须区分开：前者还能被下一轮捞起来重试，后者已经超过重试上限，
 * 只能等人工处理。混成一个状态，要么永远重试打爆下游，要么第一次失败就放弃。
 */
public enum SettlementStatus {

    /** 待结算 */
    PENDING,
    /** 结算完成 */
    DONE,
    /** 本轮失败，但未达重试上限，下一轮继续 */
    FAILED,
    /** 超过重试上限，不再自动重试 */
    DEAD;

    public boolean retryable(int maxRetry, int attempts) {
        return this != DONE && this != DEAD && attempts < maxRetry;
    }
}