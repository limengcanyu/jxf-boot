package org.asura.code.executor.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("CodeExecutorProperties：边界参数兜底")
class CodeExecutorPropertiesTest {

    @Test
    @DisplayName("显式传值原样保留")
    void keepExplicitValues() {
        CodeExecutorProperties properties =
                new CodeExecutorProperties(true, Duration.ofSeconds(3), 1024, 2048);

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(properties.maxOutputBytes()).isEqualTo(1024);
        assertThat(properties.maxSourceBytes()).isEqualTo(2048);
    }

    @Test
    @DisplayName("超时为空/为零/为负都回到 10 秒")
    void fallbackTimeout() {
        assertThat(new CodeExecutorProperties(false, null, 1, 1).timeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(new CodeExecutorProperties(false, Duration.ZERO, 1, 1).timeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(new CodeExecutorProperties(false, Duration.ofSeconds(-5), 1, 1).timeout())
                .isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("输出上限非正数回到 16384")
    void fallbackMaxOutput() {
        assertThat(new CodeExecutorProperties(false, Duration.ofSeconds(1), 0, 1).maxOutputBytes()).isEqualTo(16384);
        assertThat(new CodeExecutorProperties(false, Duration.ofSeconds(1), -1, 1).maxOutputBytes()).isEqualTo(16384);
    }

    @Test
    @DisplayName("源码上限非正数回到 65536")
    void fallbackMaxSource() {
        assertThat(new CodeExecutorProperties(false, Duration.ofSeconds(1), 1, 0).maxSourceBytes()).isEqualTo(65536);
        assertThat(new CodeExecutorProperties(false, Duration.ofSeconds(1), 1, -8).maxSourceBytes()).isEqualTo(65536);
    }
}