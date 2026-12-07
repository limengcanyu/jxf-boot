package org.asura.camunda.api;

import jakarta.validation.Valid;
import org.asura.camunda.api.dto.CompleteTaskRequest;
import org.asura.camunda.api.dto.TaskView;
import org.asura.camunda.api.dto.ApiResponse;
import org.asura.camunda.common.PageResult;
import org.asura.camunda.process.WorkflowTaskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final WorkflowTaskService taskService;

    public TaskController(WorkflowTaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    public ApiResponse<PageResult<TaskView>> page(
            @RequestParam(required = false) String assignee,
            @RequestParam(required = false) String candidateUser,
            @RequestParam(required = false) String candidateGroup,
            @RequestParam(required = false) String processDefinitionKey,
            @RequestParam(required = false) String processInstanceId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        return ApiResponse.ok(taskService.page(assignee, candidateUser, candidateGroup,
                processDefinitionKey, processInstanceId, p, s));
    }

    @GetMapping("/{taskId}/variables")
    public ApiResponse<Map<String, Object>> variables(@PathVariable String taskId) {
        return ApiResponse.ok(taskService.variables(taskId));
    }

    @PostMapping("/{taskId}/claim")
    public ApiResponse<Void> claim(@PathVariable String taskId, @RequestParam String userId) {
        taskService.claim(taskId, userId);
        return ApiResponse.ok();
    }

    @PostMapping("/{taskId}/unclaim")
    public ApiResponse<Void> unclaim(@PathVariable String taskId) {
        taskService.unclaim(taskId);
        return ApiResponse.ok();
    }

    @PostMapping("/{taskId}/delegate")
    public ApiResponse<Void> delegate(@PathVariable String taskId, @RequestParam String userId) {
        taskService.delegate(taskId, userId);
        return ApiResponse.ok();
    }

    @PostMapping("/{taskId}/resolve")
    public ApiResponse<Void> resolve(@PathVariable String taskId,
                                     @RequestBody(required = false) Map<String, Object> variables) {
        taskService.resolve(taskId, variables);
        return ApiResponse.ok();
    }

    @PostMapping("/{taskId}/complete")
    public ApiResponse<Void> complete(@PathVariable String taskId,
                                      @Valid @RequestBody(required = false) CompleteTaskRequest request) {
        taskService.complete(taskId, request);
        return ApiResponse.ok();
    }
}
