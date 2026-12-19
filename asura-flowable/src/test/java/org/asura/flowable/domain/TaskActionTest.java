package org.asura.flowable.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 动作码解析：大小写不敏感，未知码返回空而不是抛异常——由调用方决定怎么报错。
 */
class TaskActionTest {

    @Test
    @DisplayName("动作码：approve/reject")
    void codes() {
        org.assertj.core.api.Assertions.assertThat(TaskAction.APPROVE.getCode()).isEqualTo("approve");
        org.assertj.core.api.Assertions.assertThat(TaskAction.REJECT.getCode()).isEqualTo("reject");
    }

    @Test
    @DisplayName("approve / reject 解析成对应动作，并带上 BPMN 需要的 approved 取值")
    void parseKnownActions() {
        assertThat(TaskAction.fromCode("approve")).contains(TaskAction.APPROVE);
        assertThat(TaskAction.fromCode("APPROVE")).contains(TaskAction.APPROVE);
        assertThat(TaskAction.fromCode("approve").orElseThrow().isApproved()).isTrue();

        assertThat(TaskAction.fromCode("reject")).contains(TaskAction.REJECT);
        assertThat(TaskAction.fromCode("reject").orElseThrow().isApproved()).isFalse();
    }

    @Test
    @DisplayName("未知动作码返回空")
    void unknownAction() {
        assertThat(TaskAction.fromCode("delegate")).isEmpty();
        assertThat(TaskAction.fromCode(null)).isEmpty();
    }
}