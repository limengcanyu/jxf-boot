package org.asura.batch.service.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * runId 是幂等键，字符集和长度必须在入口就卡住：带空格的 runId 拼进 identifying parameters
 * 虽然不会报错，但同一个逻辑运行会因为空格被当成两次。
 */
class LaunchCommandTest {

    @Test
    void acceptsLegalRunId() {
        assertThat(new LaunchCommand("order-2026_12_09").runId()).isEqualTo("order-2026_12_09");
    }

    @Test
    void rejectsBlankRunId() {
        assertThatThrownBy(() -> new LaunchCommand(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LaunchCommand("  ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsIllegalCharacters() {
        assertThatThrownBy(() -> new LaunchCommand("bad id!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runId");
    }

    @Test
    void rejectsOverlongRunId() {
        assertThatThrownBy(() -> new LaunchCommand("x".repeat(65)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runId");
        assertThat(new LaunchCommand("x".repeat(64)).runId()).hasSize(64);
    }
}
