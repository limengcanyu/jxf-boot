package org.asura.webflux.domain;

/**
 * 一次温度采样。
 *
 * @param roomId        机房编号
 * @param celsius       摄氏温度，保留一位小数
 * @param overheating   是否超过该机房的阈值
 * @param atEpochMilli  采样时间
 */
public record SensorReading(String roomId, double celsius, boolean overheating, long atEpochMilli) {

    public SensorReading {
        if (roomId == null || roomId.isBlank()) {
            throw new IllegalArgumentException("机房编号不能为空");
        }
        if (celsius < -50 || celsius > 200) {
            throw new IllegalArgumentException("温度超出合理范围: " + celsius);
        }
        if (atEpochMilli <= 0) {
            throw new IllegalArgumentException("采样时间必须是正数毫秒戳，实际 " + atEpochMilli);
        }
    }

    /** 按机房阈值判定是否过热。 */
    public static SensorReading of(RoomProfile profile, double celsius) {
        return new SensorReading(profile.roomId(), celsius,
                celsius > profile.thresholdCelsius(), System.currentTimeMillis());
    }
}
