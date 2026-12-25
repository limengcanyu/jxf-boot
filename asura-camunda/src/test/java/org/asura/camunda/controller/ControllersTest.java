package org.asura.camunda.controller;

import org.asura.camunda.domain.LeaveRequest;
import org.asura.camunda.domain.LeaveRequestService;
import org.asura.camunda.dto.ApiResponse;
import org.asura.camunda.dto.CompleteTaskRequest;
import org.asura.camunda.dto.LeaveSubmitRequest;
import org.asura.camunda.dto.PageResult;
import org.asura.camunda.dto.ProcessDefinitionView;
import org.asura.camunda.dto.ProcessInstanceView;
import org.asura.camunda.dto.StartProcessRequest;
import org.asura.camunda.dto.TaskView;
import org.asura.camunda.process.HistoryQueryService;
import org.asura.camunda.process.ProcessDefinitionService;
import org.asura.camunda.process.ProcessInstanceService;
import org.asura.camunda.process.WorkflowTaskService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 控制器层：参数归一化（page/size/sampleSize 的上下界）与返回值包装。
 * 直接实例化而不是 @WebMvcTest——安全链需要完整上下文，HTTP 契约已由 HttpApiIT 覆盖。
 */
class ControllersTest {

    @Test
    @DisplayName("流程定义分页：page<1 归 1，size 截到 1~100")
    void definitionPageNormalizes() {
        ProcessDefinitionService service = mock(ProcessDefinitionService.class);
        when(service.page(any(), any(), anyInt(), anyInt())).thenReturn(PageResult.of(List.of(), 0, 1, 100));
        ProcessDefinitionController controller = new ProcessDefinitionController(service);

        controller.page("k", "n", 0, 5000);
        verify(service).page("k", "n", 1, 100);

        controller.page(null, null, 3, 0);
        verify(service).page(null, null, 3, 1);
    }

    @Test
    @DisplayName("流程定义管理动作：latest/suspend/activate/deploy/delete 都透传")
    void definitionActionsDelegate() {
        ProcessDefinitionService service = mock(ProcessDefinitionService.class);
        when(service.deployFromClasspath("processes/leave-approval.bpmn", null)).thenReturn("dep-1");
        ProcessDefinitionController controller = new ProcessDefinitionController(service);

        controller.latest("leaveApproval");
        controller.suspend("id-1");
        controller.activate("id-1");
        controller.deleteDeployment("dep-1", true);
        ApiResponse<Map<String, String>> response = controller.deploy("processes/leave-approval.bpmn", null);

        assertThat(response.data()).containsEntry("deploymentId", "dep-1");
        verify(service).latest("leaveApproval");
        verify(service).suspend("id-1");
        verify(service).activate("id-1");
        verify(service).deleteDeployment("dep-1", true);
    }

    @Test
    @DisplayName("流程实例分页：page/size 归一化后调用 service")
    void instancePageNormalizes() {
        ProcessInstanceService service = mock(ProcessInstanceService.class);
        when(service.page(any(), any(), any(), anyInt(), anyInt())).thenReturn(PageResult.of(List.of(), 0, 1, 20));
        ProcessInstanceController controller = new ProcessInstanceController(service);

        controller.page("leaveApproval", "BK-1", true, -3, 9999);

        verify(service).page("leaveApproval", "BK-1", true, 1, 100);
    }

    @Test
    @DisplayName("流程实例：启动/查询/变量/挂起/激活/删除/消息/信号全部透传")
    void instanceActionsDelegate() {
        ProcessInstanceService service = mock(ProcessInstanceService.class);
        ProcessInstanceView view = new ProcessInstanceView("pi-1", "leaveApproval:1:1", "leaveApproval", "BK-1",
                false, false, Instant.EPOCH, null, null);
        when(service.start(any())).thenReturn(view);
        when(service.get("pi-1")).thenReturn(view);
        when(service.variables("pi-1")).thenReturn(Map.of("x", 1));
        when(service.startByMessage(any(), any(), any())).thenReturn(view);
        ProcessInstanceController controller = new ProcessInstanceController(service);

        assertThat(controller.start(new StartProcessRequest("leaveApproval", "BK-1", Map.of())).data()).isEqualTo(view);
        assertThat(controller.get("pi-1").data()).isEqualTo(view);
        assertThat(controller.variables("pi-1").data()).containsEntry("x", 1);
        controller.suspend("pi-1");
        controller.activate("pi-1");
        controller.delete("pi-1", "manual");
        assertThat(controller.startByMessage("orderCreated", "ORD-1", Map.of()).data()).isEqualTo(view);
        controller.correlateMessage("paymentReceived", "ORD-1", Map.of());
        controller.broadcastSignal("refresh", null);

        verify(service).suspend("pi-1");
        verify(service).activate("pi-1");
        verify(service).delete("pi-1", "manual");
        verify(service).startByMessage("orderCreated", "ORD-1", Map.of());
        verify(service).correlateMessage("paymentReceived", "ORD-1", Map.of());
        verify(service).broadcastSignal("refresh", null);
    }

    @Test
    @DisplayName("任务接口：分页归一化与六种动作透传")
    void taskActionsDelegate() {
        WorkflowTaskService service = mock(WorkflowTaskService.class);
        when(service.page(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(PageResult.of(List.of(), 0, 1, 100));
        TaskController controller = new TaskController(service);

        controller.page("alice", null, "managers", "leaveApproval", "pi-1", 0, 500);
        verify(service).page("alice", null, "managers", "leaveApproval", "pi-1", 1, 100);

        when(service.variables("t-1")).thenReturn(Map.of("approved", true));
        assertThat(controller.variables("t-1").data()).containsEntry("approved", true);

        controller.claim("t-1", "alice");
        controller.unclaim("t-1");
        controller.delegate("t-1", "bob");
        controller.resolve("t-1", Map.of("ok", true));
        controller.complete("t-1", new CompleteTaskRequest(Map.of("approved", true), "同意"));

        verify(service).claim("t-1", "alice");
        verify(service).unclaim("t-1");
        verify(service).delegate("t-1", "bob");
        verify(service).resolve("t-1", Map.of("ok", true));
        verify(service).complete(eq("t-1"), any(CompleteTaskRequest.class));
    }

    @Test
    @DisplayName("无返回值的动作也必须包一层 OK envelope：不能把 return ApiResponse.ok() 写成 return null")
    void voidActionsStillReturnOkEnvelope() {
        ProcessInstanceService instanceService = mock(ProcessInstanceService.class);
        ProcessInstanceController instanceController = new ProcessInstanceController(instanceService);

        assertOkEnvelope(instanceController.suspend("pi-1"));
        assertOkEnvelope(instanceController.activate("pi-1"));
        assertOkEnvelope(instanceController.delete("pi-1", "manual"));
        assertOkEnvelope(instanceController.correlateMessage("paymentReceived", "ORD-1", Map.of()));
        assertOkEnvelope(instanceController.broadcastSignal("refresh", Map.of()));

        WorkflowTaskService taskService = mock(WorkflowTaskService.class);
        TaskController taskController = new TaskController(taskService);

        assertOkEnvelope(taskController.claim("t-1", "alice"));
        assertOkEnvelope(taskController.unclaim("t-1"));
        assertOkEnvelope(taskController.delegate("t-1", "bob"));
        assertOkEnvelope(taskController.resolve("t-1", Map.of("ok", true)));
        assertOkEnvelope(taskController.complete("t-1", new CompleteTaskRequest(Map.of(), "同意")));

        ProcessDefinitionService definitionService = mock(ProcessDefinitionService.class);
        ProcessDefinitionController definitionController = new ProcessDefinitionController(definitionService);

        assertOkEnvelope(definitionController.suspend("id-1"));
        assertOkEnvelope(definitionController.activate("id-1"));
        assertOkEnvelope(definitionController.deleteDeployment("dep-1", false));
    }

    @Test
    @DisplayName("三个分页端点把 service 的 PageResult 原样放进 data，latest 同理")
    void pageAndLatestCarryServiceResult() {
        PageResult<ProcessInstanceView> instances = PageResult.of(List.of(), 7, 2, 20);
        ProcessInstanceService instanceService = mock(ProcessInstanceService.class);
        when(instanceService.page(any(), any(), any(), anyInt(), anyInt())).thenReturn(instances);
        assertThat(new ProcessInstanceController(instanceService).page(null, null, null, 2, 20).data())
                .isSameAs(instances);

        PageResult<TaskView> tasks = PageResult.of(List.of(), 3, 1, 50);
        WorkflowTaskService taskService = mock(WorkflowTaskService.class);
        when(taskService.page(any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(tasks);
        assertThat(new TaskController(taskService).page(null, null, null, null, null, 1, 50).data())
                .isSameAs(tasks);

        PageResult<ProcessDefinitionView> definitions = PageResult.of(List.of(), 2, 1, 10);
        ProcessDefinitionView latest = new ProcessDefinitionView("id-1", "leaveApproval", "请假", 3,
                false, "dep-1", "leave-approval.bpmn");
        ProcessDefinitionService definitionService = mock(ProcessDefinitionService.class);
        when(definitionService.page(any(), any(), anyInt(), anyInt())).thenReturn(definitions);
        when(definitionService.latest("leaveApproval")).thenReturn(latest);
        ProcessDefinitionController definitionController = new ProcessDefinitionController(definitionService);

        assertThat(definitionController.page(null, null, 1, 10).data()).isSameAs(definitions);
        assertThat(definitionController.latest("leaveApproval").data()).isSameAs(latest);
    }

    private static void assertOkEnvelope(ApiResponse<Void> response) {
        assertThat(response).isNotNull();
        assertThat(response.code()).isEqualTo("OK");
        assertThat(response.message()).isEqualTo("success");
        assertThat(response.data()).isNull();
    }

    @Test
    @DisplayName("历史接口：活动、任务、平均时长（sampleSize 截到 1~1000）")
    void historyEndpoints() {
        HistoryQueryService service = mock(HistoryQueryService.class);
        when(service.activities("pi-1")).thenReturn(List.of());
        when(service.tasks("pi-1")).thenReturn(List.of());
        when(service.averageDurationSeconds("leaveApproval", 1000)).thenReturn(42L);
        HistoryController controller = new HistoryController(service);

        assertThat(controller.activities("pi-1").data()).isEmpty();
        assertThat(controller.tasks("pi-1").data()).isEmpty();
        assertThat(controller.duration("leaveApproval", 5000).data()).containsEntry("averageSeconds", 42L);

        when(service.averageDurationSeconds("leaveApproval", 1)).thenReturn(0L);
        controller.duration("leaveApproval", 0);
        verify(service).averageDurationSeconds("leaveApproval", 1);
    }

    @Test
    @DisplayName("请假接口：提交把请求转成命令，查询把实体转成视图")
    void leaveEndpoints() {
        LeaveRequestService service = mock(LeaveRequestService.class);
        LeaveRequestService.SubmitResult result = new LeaveRequestService.SubmitResult(
                1L, "BK-1", "pi-1", "RUNNING", false);
        when(service.submit(any())).thenReturn(result);
        LeaveRequest request = new LeaveRequest("BK-1", "alice", 2, "回家");
        when(service.getByBusinessKey("BK-1")).thenReturn(request);
        LeaveController controller = new LeaveController(service);

        assertThat(controller.submit(new LeaveSubmitRequest("BK-1", "alice", 2, "回家")).data()).isEqualTo(result);
        assertThat(controller.get("BK-1").data().businessKey()).isEqualTo("BK-1");

        verify(service).submit(new LeaveRequestService.SubmitCommand("BK-1", "alice", 2, "回家"));
    }
}