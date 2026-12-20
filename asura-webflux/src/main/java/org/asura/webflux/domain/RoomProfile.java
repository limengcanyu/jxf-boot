package org.asura.webflux.domain;

/**
 * 机房配置。
 *
 * <p>{@code sensorLatencyMillis} 是这个示例里最关键的一个字段：它代表「温度传感器接口要多久才回」。
 * 因为演示环境没有真实下游，聚合层就用它来模拟一个慢调用——慢过超时时间的机房会走降级分支，
 * 让「超时 + 兜底」这段代码在测试里真的被执行到，而不是永远停在 happy path。</p>
 *
 * @param roomId              机房编号
 * @param name                机房名称
 * @param thresholdCelsius    过热阈值
 * @param baselineCelsius     基准温度，采样值在它附近抖动
 * @param sensorLatencyMillis 模拟下游温度接口的耗时
 */
public record RoomProfile(
        String roomId,
        String name,
        double thresholdCelsius,
        double baselineCelsius,
        int sensorLatencyMillis) {

    public RoomProfile {
        if (roomId == null || roomId.isBlank()) {
            throw new IllegalArgumentException("机房编号不能为空");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("机房名称不能为空");
        }
        if (sensorLatencyMillis < 0) {
            throw new IllegalArgumentException("模拟下游耗时不能为负，实际 " + sensorLatencyMillis);
        }
    }

    /**
     * 是否慢到会触发降级，供接口层提前告知调用方。
     *
     * <p>参数是 {@code long}：超时配置本身就是 {@code long}，在中间某一层收窄成 {@code int}
     * 会因为溢出变成负数，于是"每个机房都会降级"这种完全相反的回答就出来了。</p>
     */
    public boolean slowDownstream(long timeoutMillis) {
        return sensorLatencyMillis >= timeoutMillis;
    }
}
