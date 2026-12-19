package org.asura.flowable.web;

import jakarta.validation.Valid;
import org.asura.flowable.service.WorkflowTaskService;
import org.asura.flowable.web.dto.CompleteTaskRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.TaskQueryRequest;
import org.asura.flowable.web.dto.TaskView;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 待办任务接口。
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final WorkflowTaskService workflowTaskService;

    public TaskController(WorkflowTaskService workflowTaskService) {
        this.workflowTaskService = workflowTaskService;
    }

    @PostMapping("/query")
    public PageResult<TaskView> query(@RequestBody(required = false) TaskQueryRequest request,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "10") int size) {
        return workflowTaskService.query(request, page, size);
    }

    @GetMapping("/{taskId}")
    public TaskView get(@PathVariable String taskId) {
        return workflowTaskService.get(taskId);
    }

    @GetMapping("/{taskId}/variables")
    public Map<String, Object> getVariables(@PathVariable String taskId) {
        return workflowTaskService.getVariables(taskId);
    }

    @PutMapping("/{taskId}/claim")
    public ResponseEntity<Void> claim(@PathVariable String taskId, @RequestParam String assignee) {
        workflowTaskService.claim(taskId, assignee);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{taskId}/unclaim")
    public ResponseEntity<Void> unclaim(@PathVariable String taskId) {
        workflowTaskService.unclaim(taskId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{taskId}/complete")
    public ResponseEntity<Void> complete(@PathVariable String taskId,
                                         @Valid @RequestBody CompleteTaskRequest request) {
        workflowTaskService.complete(taskId, request);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{taskId}/delegate")
    public ResponseEntity<Void> delegate(@PathVariable String taskId,
                                         @RequestParam String assignee,
                                         @RequestParam(required = false) String comment) {
        workflowTaskService.delegate(taskId, assignee, comment);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{taskId}/resolve")
    public ResponseEntity<Void> resolve(@PathVariable String taskId,
                                        @RequestParam(required = false) String comment) {
        workflowTaskService.resolve(taskId, comment);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{taskId}/assign")
    public ResponseEntity<Void> assign(@PathVariable String taskId, @RequestParam String assignee) {
        workflowTaskService.assign(taskId, assignee);
        return ResponseEntity.noContent().build();
    }
}