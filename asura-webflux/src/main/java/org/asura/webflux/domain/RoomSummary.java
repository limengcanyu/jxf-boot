package org.asura.webflux.domain;

/**
 * 机房聚合结果。
 *
 * @param source 数据来源：{@code LIVE} 表示下游都按时返回；{@code DEGRADED} 表示超时后用了兜底值。
 *               把这个字段暴露出来，调用方才知道「这个温度可不可信」。
 */
public record RoomSummary(
        String roomId,
        double celsius,
        boolean overheating,
        long alertCount,
        String source) {

    public static RoomSummary live(RoomProfile profile, double celsius, long alertCount) {
        return new RoomSummary(profile.roomId(), celsius, celsius > profile.thresholdCelsius(), alertCount, "LIVE");
    }

    /**
     * 降级：温度取基准值，告警数按 0 处理，并标明不可信。
     *
     * <p>过热判定必须跟着这个基准值算，不能写死 {@code false}：降级说明的是"这个温度不是刚测的、
     * 告警数也不知道"，不是"这个机房不热"。写死之后又慢又热的机房会返回
     * {@code {celsius: 27.8, threshold: 26.0, overheating: false}}——同一个响应体自相矛盾，
     * 前端按 {@code overheating} 判断就不会报警。</p>
     */
    public static RoomSummary degraded(RoomProfile profile) {
        double celsius = profile.baselineCelsius();
        return new RoomSummary(profile.roomId(), celsius, celsius > profile.thresholdCelsius(), 0L, "DEGRADED");
    }

    public boolean degradedMode() {
        return "DEGRADED".equals(source);
    }
}
