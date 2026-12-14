package org.asura.flowable.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 状态码是对外契约，改字符串就是破坏兼容；fromCode 大小写敏感（库里存的就是小写）。
 */
class ProcessStatusTest {

    @Test
    @DisplayName("四个状态的 code/description 固定")
    void codesAndDescriptions() {
        assertThat(ProcessStatus.RUNNING.getCode()).isEqualTo("running");
        assertThat(ProcessStatus.RUNNING.getDescription()).isEqualTo("运行中");
        assertThat(ProcessStatus.SUSPENDED.getCode()).isEqualTo("suspended");
        assertThat(ProcessStatus.SUSPENDED.getDescription()).isEqualTo("已挂起");
        assertThat(ProcessStatus.COMPLETED.getCode()).isEqualTo("completed");
        assertThat(ProcessStatus.COMPLETED.getDescription()).isEqualTo("已完成");
        assertThat(ProcessStatus.TERMINATED.getCode()).isEqualTo("terminated");
        assertThat(ProcessStatus.TERMINATED.getDescription()).isEqualTo("已终止");
    }

    @Test
    @DisplayName("fromCode：命中返回值，未知与 null 返回 empty")
    void fromCode() {
        assertThat(ProcessStatus.fromCode("running")).contains(ProcessStatus.RUNNING);
        assertThat(ProcessStatus.fromCode("terminated")).contains(ProcessStatus.TERMINATED);
        assertThat(ProcessStatus.fromCode("RUNNING")).isEmpty();
        assertThat(ProcessStatus.fromCode("unknown")).isEmpty();
        assertThat(ProcessStatus.fromCode(null)).isEmpty();
    }
}
