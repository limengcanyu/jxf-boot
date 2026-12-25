package org.asura.camunda.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请假单状态机：DRAFT → RUNNING → APPROVED/REJECTED。
 *
 * <p>状态字符串是接口返回和审计筛选的依据，写错一个词（比如 APPROVED 拼成 APPROVE）
 * 就再也对不上数据库里的历史数据。
 */
class LeaveRequestTest {

    @Test
    @DisplayName("新建是 DRAFT，创建与更新时间一致")
    void newRequestIsDraft() {
        LeaveRequest request = new LeaveRequest("bk-1", "rock", 3, "看病");

        assertThat(request.getStatus()).isEqualTo("DRAFT");
        // 三个业务字段必须有 getter 返回真实值：视图层按它们拼返回体，
        // 一旦 getter 被改成返回 "" 或 0，接口仍 200、只是申请人变成空白、天数变成 0
        assertThat(request.getApplicant()).isEqualTo("rock");
        assertThat(request.getLeaveDays()).isEqualTo(3);
        assertThat(request.getReason()).isEqualTo("看病");
        assertThat(request.getProcessInstanceId()).isNull();
        assertThat(request.getCreatedAt()).isNotNull();
        assertThat(request.getUpdatedAt()).isEqualTo(request.getCreatedAt());
    }

    @Test
    @DisplayName("JPA 用的无参构造器可用，字段保持未初始化")
    void jpaConstructor() throws Exception {
        var constructor = LeaveRequest.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        LeaveRequest request = constructor.newInstance();

        assertThat(request.getBusinessKey()).isNull();
        assertThat(request.getStatus()).isNull();
        assertThat(request.getId()).isNull();
    }

    @Test
    @DisplayName("启动流程后转 RUNNING 并记下实例 id")
    void markRunningUpdatesStatusAndInstance() {
        LeaveRequest request = new LeaveRequest("bk-1", "rock", 3, null);

        request.markRunning("pi-1");

        assertThat(request.getStatus()).isEqualTo("RUNNING");
        assertThat(request.getProcessInstanceId()).isEqualTo("pi-1");
        assertThat(request.getUpdatedAt()).isAfterOrEqualTo(request.getCreatedAt());
    }

    @Test
    @DisplayName("审批通过置 APPROVED，驳回置 REJECTED")
    void finishMapsBooleanToStatus() {
        LeaveRequest approved = new LeaveRequest("bk-1", "rock", 3, null);
        approved.markRunning("pi-1");
        approved.finish(true);
        assertThat(approved.getStatus()).isEqualTo("APPROVED");

        LeaveRequest rejected = new LeaveRequest("bk-2", "rock", 3, null);
        rejected.markRunning("pi-2");
        rejected.finish(false);
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
    }
}