package org.asura.flowable.web;

import jakarta.validation.Valid;
import org.asura.flowable.service.ProcessHistoryService;
import org.asura.flowable.service.ProcessDiagramService;
import org.asura.flowable.service.ProcessInstanceService;
import org.asura.flowable.web.dto.ActivityView;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.StartProcessRequest;
import org.asura.flowable.web.dto.TaskHistoryView;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * 流程实例接口。
 */
@RestController
@RequestMapping("/api/process-instances")
public class ProcessInstanceController {

    private final ProcessInstanceService processInstanceService;
    private final ProcessHistoryService processHistoryService;
    private final ProcessDiagramService processDiagramService;

    public ProcessInstanceController(ProcessInstanceService processInstanceService,
                                     ProcessHistoryService processHistoryService,
                                     ProcessDiagramService processDiagramService) {
        this.processInstanceService = processInstanceService;
        this.processHistoryService = processHistoryService;
        this.processDiagramService = processDiagramService;
    }

    @PostMapping
    public ResponseEntity<ProcessInstanceView> start(@Valid @RequestBody StartProcessRequest request) {
        ProcessInstanceView view = processInstanceService.start(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(view.processInstanceId())
                .toUri();
        return ResponseEntity.created(location).body(view);
    }

    @GetMapping("/{processInstanceId}")
    public ProcessInstanceView get(@PathVariable String processInstanceId) {
        return processInstanceService.get(processInstanceId);
    }

    @PutMapping("/{processInstanceId}/suspend")
    public ResponseEntity<Void> suspend(@PathVariable String processInstanceId) {
        processInstanceService.suspend(processInstanceId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{processInstanceId}/activate")
    public ResponseEntity<Void> activate(@PathVariable String processInstanceId) {
        processInstanceService.activate(processInstanceId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{processInstanceId}")
    public ResponseEntity<Void> terminate(@PathVariable String processInstanceId,
                                          @RequestParam(required = false) String reason) {
        processInstanceService.terminate(processInstanceId, reason);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{processInstanceId}/variables")
    public Map<String, Object> getVariables(@PathVariable String processInstanceId) {
        return processInstanceService.getVariables(processInstanceId);
    }

    @PutMapping("/{processInstanceId}/variables")
    public ResponseEntity<Void> setVariables(@PathVariable String processInstanceId,
                                             @RequestBody Map<String, Object> variables) {
        processInstanceService.setVariables(processInstanceId, variables);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{processInstanceId}/tasks")
    public List<TaskHistoryView> historyTasks(@PathVariable String processInstanceId) {
        return processHistoryService.tasks(processInstanceId);
    }

    @GetMapping("/{processInstanceId}/activities")
    public List<ActivityView> activities(@PathVariable String processInstanceId) {
        return processHistoryService.activities(processInstanceId);
    }

    @GetMapping(value = "/{processInstanceId}/diagram", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] diagram(@PathVariable String processInstanceId) {
        return processDiagramService.instanceDiagram(processInstanceId);
    }
}