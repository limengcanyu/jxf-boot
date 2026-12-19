package org.asura.webflux.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class SensorReadingTest {

    private static final RoomProfile PROFILE = new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30);

    @Test
    void rejectsBlankRoomId() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SensorReading(" ", 20.0, false, 1L))
                .withMessageContaining("机房编号不能为空");
    }

    @Test
    void rejectsNullRoomId() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SensorReading(null, 20.0, false, 1L))
                .withMessageContaining("机房编号不能为空");
    }

    @Test
    void rejectsImpossibleCelsius() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SensorReading("nj-1", 500.0, false, 1L))
                .withMessageContaining("温度超出合理范围");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SensorReading("nj-1", -80.0, false, 1L))
                .withMessageContaining("温度超出合理范围");
    }

    @Test
    void rejectsNonPositiveTimestamp() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SensorReading("nj-1", 20.0, false, 0L))
                .withMessageContaining("采样时间必须是正数毫秒戳");
    }

    @Test
    void flagsOverheatingStrictlyAboveThreshold() {
        assertThat(SensorReading.of(PROFILE, 28.0).overheating()).isFalse();
        assertThat(SensorReading.of(PROFILE, 28.1).overheating()).isTrue();
    }

    @Test
    void stampsCurrentTimeAndRoomOfProfile() {
        long before = System.currentTimeMillis();
        SensorReading reading = SensorReading.of(PROFILE, 25.0);

        assertThat(reading.roomId()).isEqualTo("nj-1");
        assertThat(reading.celsius()).isEqualTo(25.0);
        assertThat(reading.atEpochMilli()).isGreaterThanOrEqualTo(before);
    }
}
