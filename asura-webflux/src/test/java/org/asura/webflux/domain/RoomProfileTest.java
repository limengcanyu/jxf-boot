package org.asura.webflux.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class RoomProfileTest {

    @Test
    void rejectsBlankFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RoomProfile(" ", "机房", 28.0, 24.0, 10))
                .withMessageContaining("机房编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RoomProfile("nj-1", "", 28.0, 24.0, 10))
                .withMessageContaining("机房名称不能为空");
    }

    @Test
    void rejectsNullFields() {
        // null 走的是 || 的短路那一侧，与空白串是两条不同的分支
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RoomProfile(null, "机房", 28.0, 24.0, 10))
                .withMessageContaining("机房编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RoomProfile("nj-1", null, 28.0, 24.0, 10))
                .withMessageContaining("机房名称不能为空");
    }

    @Test
    void acceptsZeroLatency() {
        // 0 表示「下游立刻返回」，是合法配置：写成 <= 会把不模拟延迟的机房直接判成配置错误
        assertThat(new RoomProfile("nj-1", "机房", 28.0, 24.0, 0).sensorLatencyMillis()).isZero();
    }

    @Test
    void rejectsNegativeLatency() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RoomProfile("nj-1", "机房", 28.0, 24.0, -1))
                .withMessageContaining("模拟下游耗时不能为负");
    }

    @Test
    void treatsLatencyEqualToTimeoutAsSlow() {
        RoomProfile profile = new RoomProfile("sh-1", "上海一号机房", 27.0, 25.0, 200);

        assertThat(profile.slowDownstream(200)).isTrue();
        assertThat(profile.slowDownstream(201)).isFalse();
    }
}
