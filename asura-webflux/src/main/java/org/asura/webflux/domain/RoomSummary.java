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

    /** 降级：温度取基准值，告警数按 0 处理，并标明不可信。 */
    public static RoomSummary degraded(RoomProfile profile) {
        return new RoomSummary(profile.roomId(), profile.baselineCelsius(), false, 0L, "DEGRADED");
    }

    public boolean degradedMode() {
        return "DEGRADED".equals(source);
    }
}
