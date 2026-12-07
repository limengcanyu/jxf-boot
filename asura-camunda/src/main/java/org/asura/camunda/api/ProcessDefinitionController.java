package org.asura.camunda.api;

import org.asura.camunda.api.dto.ProcessDefinitionView;
import org.asura.camunda.api.dto.ApiResponse;
import org.asura.camunda.common.PageResult;
import org.asura.camunda.process.ProcessDefinitionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 流程定义接口。
 * 查询对所有业务用户开放；挂起、激活、部署、删除属于管理动作，需要 WORKFLOW_ADMIN。
 */
@RestController
@RequestMapping("/api/definitions")
public class ProcessDefinitionController {

    private final ProcessDefinitionService definitionService;

    public ProcessDefinitionController(ProcessDefinitionService definitionService) {
        this.definitionService = definitionService;
    }

    @GetMapping
    public ApiResponse<PageResult<ProcessDefinitionView>> page(
            @RequestParam(required = false) String key,
            @RequestParam(required = false) String name,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(definitionService.page(key, name, normalize(page), normalizeSize(size)));
    }

    @GetMapping("/{key}/latest")
    public ApiResponse<ProcessDefinitionView> latest(@PathVariable String key) {
        return ApiResponse.ok(definitionService.latest(key));
    }

    @PreAuthorize("hasRole('WORKFLOW_ADMIN')")
    @PutMapping("/{id}/suspend")
    public ApiResponse<Void> suspend(@PathVariable String id) {
        definitionService.suspend(id);
        return ApiResponse.ok();
    }

    @PreAuthorize("hasRole('WORKFLOW_ADMIN')")
    @PutMapping("/{id}/activate")
    public ApiResponse<Void> activate(@PathVariable String id) {
        definitionService.activate(id);
        return ApiResponse.ok();
    }

    @PreAuthorize("hasRole('WORKFLOW_ADMIN')")
    @PostMapping("/deploy")
    public ApiResponse<Map<String, String>> deploy(
            @RequestParam String resource,
            @RequestParam(required = false) String deploymentName) {
        String deploymentId = definitionService.deployFromClasspath(resource, deploymentName);
        return ApiResponse.ok(Map.of("deploymentId", deploymentId));
    }

    @PreAuthorize("hasRole('WORKFLOW_ADMIN')")
    @DeleteMapping("/deployments/{deploymentId}")
    public ApiResponse<Void> deleteDeployment(@PathVariable String deploymentId,
                                              @RequestParam(defaultValue = "false") boolean cascade) {
        definitionService.deleteDeployment(deploymentId, cascade);
        return ApiResponse.ok();
    }

    private static int normalize(int page) {
        return Math.max(page, 1);
    }

    private static int normalizeSize(int size) {
        return Math.min(Math.max(size, 1), 100);
    }
}
