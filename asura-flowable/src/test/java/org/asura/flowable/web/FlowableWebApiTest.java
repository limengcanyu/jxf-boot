package org.asura.flowable.web;

import org.asura.flowable.exception.TaskNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.service.ProcessDefinitionService;
import org.asura.flowable.service.ProcessDiagramService;
import org.asura.flowable.service.ProcessHistoryService;
import org.asura.flowable.service.ProcessInstanceService;
import org.asura.flowable.service.WorkflowTaskService;
import org.asura.flowable.web.dto.ActivityView;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.asura.flowable.web.dto.TaskView;
import org.asura.flowable.web.exception.ApiExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 三个流程接口的 Web 层切片。
 *
 * <p>重点在 HTTP 语义和错误体形状：创建成功要带 Location、操作成功是 204、
 * 业务异常走 application/problem+json 并带稳定的 code，参数校验失败要把字段错误摊平。
 */
@WebMvcTest({TaskController.class, ProcessDefinitionController.class, ProcessInstanceController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiExceptionHandler.class)
class FlowableWebApiTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private WorkflowTaskService taskService;

    @MockitoBean
    private ProcessDefinitionService definitionService;

    @MockitoBean
    private ProcessInstanceService instanceService;

    @MockitoBean
    private ProcessHistoryService historyService;

    @MockitoBean
    private ProcessDiagramService diagramService;

    private static TaskView taskView(String id) {
        return new TaskView(id, "部门审批", "deptApprove", null, "pi-1", "leave",
                "请假流程", "bz-1", "alice", List.of("alice"), List.of("manager"), NOW, null, 50);
    }

    private static ProcessDefinitionView definitionView(String id) {
        return new ProcessDefinitionView(id, "leave", "请假", 2, null, "dep-1",
                "leave.bpmn20.xml", false, NOW);
    }

    private static ProcessInstanceView instanceView(String id) {
        return new ProcessInstanceView(id, "pd-1", "leave", "请假", "bz-1",
                "RUNNING", "运行中", "alice", Map.of("days", 3), NOW, null, null);
    }

    // ---------------- 待办任务 ----------------

    @Test
    @DisplayName("任务列表：分页参数从 query string 取，默认 1/10")
    void taskQueryUsesPagingParams() throws Exception {
        when(taskService.query(any(), eq(2), eq(5)))
                .thenReturn(PageResult.of(List.of(taskView("t1")), 6, 2, 5));

        mvc.perform(post("/api/tasks/query").param("page", "2").param("size", "5")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"claimed\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].taskId").value("t1"))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    @DisplayName("任务列表允许不带请求体（列表页首次进入只翻页）")
    void taskQueryWithoutBody() throws Exception {
        when(taskService.query(any(), anyInt(), anyInt()))
                .thenReturn(PageResult.of(List.of(), 0, 1, 10));

        mvc.perform(post("/api/tasks/query"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    @DisplayName("分页越界由服务层抛 IllegalArgumentException，落成 400 + INVALID_REQUEST")
    void taskQueryInvalidPaging() throws Exception {
        when(taskService.query(any(), eq(0), eq(10)))
                .thenThrow(new IllegalArgumentException("page 必须大于等于 1，当前 0"));

        mvc.perform(post("/api/tasks/query").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/problem+json")))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("GET /api/tasks/{id}：返回任务详情")
    void getTask() throws Exception {
        when(taskService.get("t1")).thenReturn(taskView("t1"));

        mvc.perform(get("/api/tasks/t1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value("t1"));
    }

    @Test
    @DisplayName("任务不存在 → 404 + 业务错误码")
    void taskMissingBecomes404() throws Exception {
        when(taskService.get("nope")).thenThrow(new TaskNotFoundException("nope"));

        mvc.perform(get("/api/tasks/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("nope")));
    }

    @Test
    @DisplayName("签收 / 取消签收 / 转办都是 204")
    void taskLifecycleEndpoints() throws Exception {
        mvc.perform(put("/api/tasks/t1/claim").param("assignee", "alice"))
                .andExpect(status().isNoContent());
        verify(taskService).claim("t1", "alice");

        mvc.perform(put("/api/tasks/t1/unclaim")).andExpect(status().isNoContent());
        verify(taskService).unclaim("t1");

        mvc.perform(put("/api/tasks/t1/assign").param("assignee", "bob"))
                .andExpect(status().isNoContent());
        verify(taskService).assign("t1", "bob");
    }


    @Test
    @DisplayName("被委派人交回任务：204，可选意见透传给服务层")
    void resolveEndpointPassesComment() throws Exception {
        mvc.perform(put("/api/tasks/t1/resolve").param("comment", "同意，交回"))
                .andExpect(status().isNoContent());
        verify(taskService).resolve("t1", "同意，交回");

        mvc.perform(put("/api/tasks/t1/resolve"))
                .andExpect(status().isNoContent());
        verify(taskService).resolve("t1", null);
    }

    @Test
    @DisplayName("路径写错是 404 API_NOT_FOUND，不能变成 500")
    void unknownPathIs404() throws Exception {
        mvc.perform(get("/api/no-such-endpoint"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("API_NOT_FOUND"));
    }

    @Test
    @DisplayName("HTTP 方法不支持是 405，不能变成 500")
    void wrongMethodIs405() throws Exception {
        mvc.perform(delete("/api/tasks/query"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    @DisplayName("签收缺 assignee 是 400（缺必需参数），不会进到服务层")
    void claimWithoutAssigneeIs400() throws Exception {
        mvc.perform(put("/api/tasks/t1/claim"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("委派带可选意见透传给服务层")
    void delegatePassesComment() throws Exception {
        mvc.perform(put("/api/tasks/t1/delegate").param("assignee", "bob").param("comment", "出差"))
                .andExpect(status().isNoContent());

        verify(taskService).delegate("t1", "bob", "出差");
    }

    @Test
    @DisplayName("完成审批：action 为空由 @NotBlank 拦下，错误信息摊在 errors 里")
    void completeValidatesAction() throws Exception {
        mvc.perform(post("/api/tasks/t1/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"同意\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("参数校验失败"))
                .andExpect(jsonPath("$.errors.action").exists());
    }

    @Test
    @DisplayName("完成审批成功是 204，意见长度超限是 400")
    void completeTask() throws Exception {
        mvc.perform(post("/api/tasks/t1/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"approve\",\"comment\":\"同意\"}"))
                .andExpect(status().isNoContent());
        verify(taskService).complete(eq("t1"), any());

        String tooLong = "x".repeat(501);
        mvc.perform(post("/api/tasks/t1/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"approve\",\"comment\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.comment").exists());
    }

    @Test
    @DisplayName("取任务变量返回原样 map")
    void taskVariables() throws Exception {
        when(taskService.getVariables("t1")).thenReturn(Map.of("days", 3));

        mvc.perform(get("/api/tasks/t1/variables"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(3));
    }

    // ---------------- 流程定义 ----------------

    @Test
    @DisplayName("定义列表带上 key 与分页")
    void definitionQuery() throws Exception {
        when(definitionService.query(eq("leave"), eq(1), eq(10)))
                .thenReturn(PageResult.of(List.of(definitionView("pd-1")), 1, 1, 10));

        mvc.perform(get("/api/process-definitions").param("key", "leave"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].processDefinitionKey").value("leave"))
                .andExpect(jsonPath("$.content[0].version").value(2));
    }

    @Test
    @DisplayName("GET /api/process-definitions/{id}：返回定义详情")
    void getDefinition() throws Exception {
        when(definitionService.get("pd-1")).thenReturn(new ProcessDefinitionView(
                "pd-1", "leave", "请假流程", 1, null, "dep-1", "leave.bpmn20.xml", false, NOW));

        mvc.perform(get("/api/process-definitions/pd-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processDefinitionId").value("pd-1"));
    }

    @Test
    @DisplayName("部署成功是 201，Location 指向新定义")
    void deployReturnsCreatedWithLocation() throws Exception {
        when(definitionService.deploy(any())).thenReturn(definitionView("pd-9"));

        mvc.perform(post("/api/process-definitions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"请假流程\",\"bpmnXml\":\"<definitions/>\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/api/process-definitions/pd-9")))
                .andExpect(jsonPath("$.processDefinitionId").value("pd-9"));
    }

    @Test
    @DisplayName("部署缺 name 是 400，错误定位到 name 字段")
    void deployValidatesName() throws Exception {
        mvc.perform(post("/api/process-definitions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bpmnXml\":\"<definitions/>\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists());
    }

    @Test
    @DisplayName("挂起 / 激活成功是 204，重复挂起是 409 + 业务码")
    void definitionSuspendAndActivate() throws Exception {
        mvc.perform(put("/api/process-definitions/pd-1/suspend")).andExpect(status().isNoContent());
        verify(definitionService).suspend("pd-1");

        mvc.perform(put("/api/process-definitions/pd-1/activate")).andExpect(status().isNoContent());
        verify(definitionService).activate("pd-1");

        org.mockito.Mockito.doThrow(new WorkflowException("DEFINITION_ALREADY_SUSPENDED",
                        HttpStatus.CONFLICT, "流程定义已挂起: pd-1"))
                .when(definitionService).suspend("pd-1");

        mvc.perform(put("/api/process-definitions/pd-1/suspend"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEFINITION_ALREADY_SUSPENDED"));
    }

    @Test
    @DisplayName("定义图以 image/png 返回二进制")
    void definitionDiagramIsPng() throws Exception {
        when(diagramService.definitionDiagram("pd-1")).thenReturn(new byte[]{(byte) 0x89, 'P', 'N', 'G'});

        mvc.perform(get("/api/process-definitions/pd-1/diagram"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(new byte[]{(byte) 0x89, 'P', 'N', 'G'}));
    }

    // ---------------- 流程实例 ----------------

    @Test
    @DisplayName("GET /api/process-instances/{id}/variables：返回变量表")
    void getInstanceVariables() throws Exception {
        when(instanceService.getVariables("pi-1")).thenReturn(Map.of("days", 2));

        mvc.perform(get("/api/process-instances/pi-1/variables"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(2));
    }

    @Test
    @DisplayName("发起实例是 201，Location 指向实例，body 带状态")
    void startInstanceReturnsCreated() throws Exception {
        when(instanceService.start(any())).thenReturn(instanceView("pi-9"));

        mvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processDefinitionKey\":\"leave\",\"businessKey\":\"bz-1\",\"initiator\":\"alice\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/api/process-instances/pi-9")))
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.variables.days").value(3));
    }

    @Test
    @DisplayName("发起时 processDefinitionKey 为空由校验拦下")
    void startValidatesDefinitionKey() throws Exception {
        mvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessKey\":\"bz-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.processDefinitionKey").exists());
    }

    @Test
    @DisplayName("查实例、挂起、激活、终止、改变量都是标准语义")
    void instanceLifecycle() throws Exception {
        when(instanceService.get("pi-1")).thenReturn(instanceView("pi-1"));
        mvc.perform(get("/api/process-instances/pi-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processInstanceId").value("pi-1"));

        mvc.perform(put("/api/process-instances/pi-1/suspend")).andExpect(status().isNoContent());
        mvc.perform(put("/api/process-instances/pi-1/activate")).andExpect(status().isNoContent());
        verify(instanceService).suspend("pi-1");
        verify(instanceService).activate("pi-1");

        mvc.perform(delete("/api/process-instances/pi-1").param("reason", "重复提单"))
                .andExpect(status().isNoContent());
        verify(instanceService).terminate("pi-1", "重复提单");

        mvc.perform(put("/api/process-instances/pi-1/variables")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":5}"))
                .andExpect(status().isNoContent());
        verify(instanceService).setVariables(eq("pi-1"), eq(Map.of("days", 5)));
    }

    @Test
    @DisplayName("已结束实例不能操作 → 409，不是 404")
    void finishedInstanceConflict() throws Exception {
        when(instanceService.get("pi-1")).thenThrow(new WorkflowException("PROCESS_ALREADY_FINISHED",
                HttpStatus.CONFLICT, "流程实例已结束，不能再操作: pi-1"));

        mvc.perform(get("/api/process-instances/pi-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROCESS_ALREADY_FINISHED"));
    }

    @Test
    @DisplayName("历史任务与节点列表按数组返回")
    void instanceHistory() throws Exception {
        when(historyService.tasks("pi-1")).thenReturn(List.of(
                new TaskHistoryView("t1", "部门审批", "deptApprove", "alice", NOW, NOW, 1000L, "同意")));
        when(historyService.activities("pi-1")).thenReturn(List.of(
                new ActivityView("start", "开始", "startEvent", null, NOW, NOW, 0L)));

        mvc.perform(get("/api/process-instances/pi-1/tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].comment").value("同意"));

        mvc.perform(get("/api/process-instances/pi-1/activities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].activityType").value("startEvent"));
    }

    @Test
    @DisplayName("实例图以 image/png 返回")
    void instanceDiagramIsPng() throws Exception {
        when(diagramService.instanceDiagram("pi-1")).thenReturn(new byte[]{1, 2});

        mvc.perform(get("/api/process-instances/pi-1/diagram"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(new byte[]{1, 2}));
    }

    @Test
    @DisplayName("未预期异常兜底成 500 且不透出堆栈")
    void unexpectedErrorBecomes500() throws Exception {
        when(instanceService.get("pi-1")).thenThrow(new IllegalStateException("engine pool exhausted"));

        mvc.perform(get("/api/process-instances/pi-1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("系统内部错误，请稍后重试"));
    }

    @Test
    @DisplayName("缺必填 query 参数是 400 INVALID_REQUEST，不能落成 500")
    void missingRequiredParameterIs400() throws Exception {
        mvc.perform(put("/api/tasks/t1/claim"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("assignee")));
    }

    @Test
    @DisplayName("分页参数不是数字是 400，不是 500")
    void nonNumericPageIs400() throws Exception {
        mvc.perform(post("/api/tasks/query").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("请求体不是合法 JSON 是 400，不是 500")
    void brokenJsonBodyIs400() throws Exception {
        mvc.perform(post("/api/tasks/t1/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
}
