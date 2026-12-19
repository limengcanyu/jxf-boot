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

    /**
     * 还能不能被下一轮捞起来。
     *
     * <p>{@code maxRetry} 是"重试上限"，不是"尝试上限"：允许配 0（只跑一次、失败直接 DEAD），
     * 所以这里夹到最小 1。整改前直接写 {@code attempts < maxRetry}，配 {@code max-retry: 0}
     * 时 {@code 0 < 0} 为假——记录停在 PENDING 永远不被取到，任务每 2 秒正常触发、processed
     * 恒为 0、不报错、也不转 DEAD，真实端口实测就是这么静默停摆的。
     *
     * @param maxRetry 重试上限，0 表示不重试但要跑一次
     * @param attempts 已尝试次数
     */
    public boolean retryable(int maxRetry, int attempts) {
        return this != DONE && this != DEAD && attempts < Math.max(1, maxRetry);
    }
}