package org.asura.camunda.api;

import jakarta.validation.Valid;
import org.asura.camunda.api.dto.ProcessInstanceView;
import org.asura.camunda.api.dto.StartProcessRequest;
import org.asura.camunda.api.dto.ApiResponse;
import org.asura.camunda.common.PageResult;
import org.asura.camunda.process.ProcessInstanceService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/instances")
public class ProcessInstanceController {

    private final ProcessInstanceService instanceService;

    public ProcessInstanceController(ProcessInstanceService instanceService) {
        this.instanceService = instanceService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ProcessInstanceView> start(@Valid @RequestBody StartProcessRequest request) {
        return ApiResponse.ok(instanceService.start(request));
    }

    @GetMapping
    public ApiResponse<PageResult<ProcessInstanceView>> page(
            @RequestParam(required = false) String definitionKey,
            @RequestParam(required = false) String businessKey,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        return ApiResponse.ok(instanceService.page(definitionKey, businessKey, active, p, s));
    }

    @GetMapping("/{id}")
    public ApiResponse<ProcessInstanceView> get(@PathVariable String id) {
        return ApiResponse.ok(instanceService.get(id));
    }

    @GetMapping("/{id}/variables")
    public ApiResponse<Map<String, Object>> variables(@PathVariable String id) {
        return ApiResponse.ok(instanceService.variables(id));
    }

    @PutMapping("/{id}/suspend")
    public ApiResponse<Void> suspend(@PathVariable String id) {
        instanceService.suspend(id);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/activate")
    public ApiResponse<Void> activate(@PathVariable String id) {
        instanceService.activate(id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String id,
                                    @RequestParam(required = false) String reason) {
        instanceService.delete(id, reason);
        return ApiResponse.ok();
    }

    /** 消息启动：对应 BPMN 的 message start event，businessKey 幂等 */
    @PostMapping("/messages/{messageName}/start")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ProcessInstanceView> startByMessage(@PathVariable String messageName,
                                                           @RequestParam(required = false) String businessKey,
                                                           @RequestBody(required = false) Map<String, Object> variables) {
        return ApiResponse.ok(instanceService.startByMessage(messageName, businessKey, variables));
    }

    /** 外部事件推进流程（如支付回调） */
    @PostMapping("/messages/{messageName}")
    public ApiResponse<Void> correlateMessage(@PathVariable String messageName,
                                              @RequestParam(required = false) String businessKey,
                                              @RequestBody(required = false) Map<String, Object> variables) {
        instanceService.correlateMessage(messageName, businessKey, variables);
        return ApiResponse.ok();
    }

    /** 广播信号，命中所有订阅该信号的实例 */
    @PostMapping("/signals/{signalName}")
    public ApiResponse<Void> broadcastSignal(@PathVariable String signalName,
                                             @RequestBody(required = false) Map<String, Object> variables) {
        instanceService.broadcastSignal(signalName, variables);
        return ApiResponse.ok();
    }
}
