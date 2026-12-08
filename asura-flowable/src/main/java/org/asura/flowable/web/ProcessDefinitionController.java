package org.asura.flowable.web;

import jakarta.validation.Valid;
import org.asura.flowable.service.ProcessDefinitionService;
import org.asura.flowable.service.ProcessDiagramService;
import org.asura.flowable.web.dto.DeployProcessRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/**
 * 流程定义接口：查询、部署、挂起/激活、取图。
 */
@RestController
@RequestMapping("/api/process-definitions")
public class ProcessDefinitionController {

    private final ProcessDefinitionService processDefinitionService;
    private final ProcessDiagramService processDiagramService;

    public ProcessDefinitionController(ProcessDefinitionService processDefinitionService,
                                       ProcessDiagramService processDiagramService) {
        this.processDefinitionService = processDefinitionService;
        this.processDiagramService = processDiagramService;
    }

    @GetMapping
    public PageResult<ProcessDefinitionView> query(@RequestParam(required = false) String key,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size) {
        return processDefinitionService.query(key, page, size);
    }

    @GetMapping("/{processDefinitionId}")
    public ProcessDefinitionView get(@PathVariable String processDefinitionId) {
        return processDefinitionService.get(processDefinitionId);
    }

    @PostMapping
    public ResponseEntity<ProcessDefinitionView> deploy(@Valid @RequestBody DeployProcessRequest request) {
        ProcessDefinitionView view = processDefinitionService.deploy(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(view.processDefinitionId())
                .toUri();
        return ResponseEntity.created(location).body(view);
    }

    @PutMapping("/{processDefinitionId}/suspend")
    public ResponseEntity<Void> suspend(@PathVariable String processDefinitionId) {
        processDefinitionService.suspend(processDefinitionId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{processDefinitionId}/activate")
    public ResponseEntity<Void> activate(@PathVariable String processDefinitionId) {
        processDefinitionService.activate(processDefinitionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(value = "/{processDefinitionId}/diagram", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] diagram(@PathVariable String processDefinitionId) {
        return processDiagramService.definitionDiagram(processDefinitionId);
    }
}