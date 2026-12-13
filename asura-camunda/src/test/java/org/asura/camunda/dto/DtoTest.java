package org.asura.camunda.dto;

import org.asura.camunda.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DTO 层：成功/失败响应包装、分页换算，以及各视图 record 的值语义（Jackson 直接依赖它们）。
 */
class DtoTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("ApiResponse：ok 带数据 / ok 空体 / fail 用错误码")
    void apiResponse() {
        ApiResponse<String> ok = ApiResponse.ok("data");
        assertThat(ok.code()).isEqualTo("OK");
        assertThat(ok.message()).isEqualTo("success");
        assertThat(ok.data()).isEqualTo("data");

        ApiResponse<Void> empty = ApiResponse.ok();
        assertThat(empty.data()).isNull();

        ApiResponse<Void> fail = ApiResponse.fail(ErrorCode.TASK_STATE_CONFLICT, "冲突");
        assertThat(fail.code()).isEqualTo(ErrorCode.TASK_STATE_CONFLICT.code());
        assertThat(fail.message()).isEqualTo("冲突");
        assertThat(fail.data()).isNull();
    }

    @Test
    @DisplayName("PageResult：直接包装不改变条目；mapper 版本逐条转换")
    void pageResult() {
        PageResult<String> plain = PageResult.of(List.of("a", "b"), 7, 2, 2);
        assertThat(plain.items()).containsExactly("a", "b");
        assertThat(plain.total()).isEqualTo(7);
        assertThat(plain.page()).isEqualTo(2);
        assertThat(plain.size()).isEqualTo(2);

        PageResult<Integer> mapped = PageResult.of(List.of("a", "bb"), 2, 1, 10, String::length);
        assertThat(mapped.items()).containsExactly(1, 2);
        assertThat(PageResult.of(List.<String>of(), 0, 1, 10, String::length).items()).isEmpty();
    }

    @Test
    @DisplayName("各 View 的 record 语义：同值相等、hash 一致、toString 含关键字段")
    void viewsBehaveAsValues() {
        ActivityView activity = new ActivityView("a1", "提交", "userTask", "alice", NOW, NOW, 10L, false);
        assertThat(activity).isEqualTo(new ActivityView("a1", "提交", "userTask", "alice", NOW, NOW, 10L, false));
        assertThat(activity).hasSameHashCodeAs(new ActivityView("a1", "提交", "userTask", "alice", NOW, NOW, 10L, false));
        assertThat(activity.toString()).contains("a1", "userTask", "alice");

        HistoricTaskView task = new HistoricTaskView("t1", "approve", "审批", "bob", NOW, NOW, 5L, "completed");
        assertThat(task).isEqualTo(new HistoricTaskView("t1", "approve", "审批", "bob", NOW, NOW, 5L, "completed"));
        assertThat(task.toString()).contains("approve", "completed");

        TaskView running = new TaskView("t1", "approve", "审批", null, "alice", List.of("managers"), NOW, null, 50, "pi-1", "leave", "BK-1");
        assertThat(running).isEqualTo(new TaskView("t1", "approve", "审批", null, "alice", List.of("managers"), NOW, null, 50, "pi-1", "leave", "BK-1"));
        assertThat(running.toString()).contains("managers", "BK-1");

        ProcessInstanceView instance = new ProcessInstanceView("pi-1", "leave:1:1", "leave", "BK-1", false, true, NOW, NOW, "done");
        assertThat(instance).isEqualTo(new ProcessInstanceView("pi-1", "leave:1:1", "leave", "BK-1", false, true, NOW, NOW, "done"));
        assertThat(instance.toString()).contains("leave:1:1", "done");

        ProcessDefinitionView definition = new ProcessDefinitionView("leave:1:1", "leave", "请假", 1, false, "dep-1", "processes/leave.bpmn");
        assertThat(definition).isEqualTo(new ProcessDefinitionView("leave:1:1", "leave", "请假", 1, false, "dep-1", "processes/leave.bpmn"));
        assertThat(definition.toString()).contains("leave", "dep-1");

        LeaveView leave = new LeaveView(1L, "BK-1", "alice", 2, "回家", "APPROVED", "pi-1", NOW, NOW);
        assertThat(leave).isEqualTo(new LeaveView(1L, "BK-1", "alice", 2, "回家", "APPROVED", "pi-1", NOW, NOW));
        assertThat(leave.toString()).contains("APPROVED", "alice");
    }

    @Test
    @DisplayName("请求体 record 可直接构造，空变量用 null 表示")
    void requests() {
        StartProcessRequest start = new StartProcessRequest("leave", null, null);
        assertThat(start.variables()).isNull();
        assertThat(start).isEqualTo(new StartProcessRequest("leave", null, null));

        CompleteTaskRequest complete = new CompleteTaskRequest(Map.of("approved", true), null);
        assertThat(complete.comment()).isNull();
        assertThat(complete).isEqualTo(new CompleteTaskRequest(Map.of("approved", true), null));

        LeaveSubmitRequest submit = new LeaveSubmitRequest("BK-1", "alice", 3, null);
        assertThat(submit.leaveDays()).isEqualTo(3);
        assertThat(submit).isEqualTo(new LeaveSubmitRequest("BK-1", "alice", 3, null));
    }
}