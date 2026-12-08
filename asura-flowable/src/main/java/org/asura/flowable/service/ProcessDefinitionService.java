package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.service.exception.InvalidRequestException;
import org.asura.flowable.service.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.service.exception.WorkflowException;
import org.asura.flowable.web.dto.DeployProcessRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.Process;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.common.engine.impl.util.io.StringStreamSource;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.repository.ProcessDefinitionQuery;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 流程定义的查询、部署与挂起。
 */
@Service
public class ProcessDefinitionService {

    private final RepositoryService repositoryService;
    private final WorkflowViewConverter converter;

    public ProcessDefinitionService(RepositoryService repositoryService, WorkflowViewConverter converter) {
        this.repositoryService = repositoryService;
        this.converter = converter;
    }

    public PageResult<ProcessDefinitionView> query(String processDefinitionKey, int page, int size) {
        PageResult.requireValid(page, size);

        ProcessDefinitionQuery query = repositoryService.createProcessDefinitionQuery();
        if (StringUtils.hasText(processDefinitionKey)) {
            query.processDefinitionKey(processDefinitionKey);
        }
        long total = query.count();
        List<ProcessDefinitionView> content = query.orderByProcessDefinitionVersion().desc()
                .listPage(PageResult.offset(page, size), size)
                .stream()
                .map(converter::toView)
                .toList();
        return PageResult.of(content, total, page, size);
    }

    public ProcessDefinitionView get(String processDefinitionId) {
        return converter.toView(requireDefinition(processDefinitionId));
    }

    /**
     * 部署一段 BPMN XML。
     *
     * <p>先解析再部署：脏 XML 直接部署会在库里留下一个空 Deployment，
     * 后续按 deploymentId 查定义全空，很难排查。解析失败按 400 返回，不落库。
     */
    public ProcessDefinitionView deploy(DeployProcessRequest request) {
        BpmnModel model = parse(request.bpmnXml());

        Deployment deployment;
        try {
            deployment = repositoryService.createDeployment()
                    .name(request.name())
                    .addString(request.name() + ".bpmn20.xml", request.bpmnXml())
                    .deploy();
        } catch (FlowableException e) {
            throw new InvalidRequestException("流程部署失败: " + e.getMessage(), e);
        }

        List<ProcessDefinition> definitions = repositoryService.createProcessDefinitionQuery()
                .deploymentId(deployment.getId())
                .list();
        if (definitions.isEmpty()) {
            throw new InvalidRequestException("BPMN 里没有可执行的流程定义（缺少 isExecutable=\"true\" 的 process）");
        }
        return converter.toView(definitions.getFirst());
    }

    public void suspend(String processDefinitionId) {
        ProcessDefinition definition = requireDefinition(processDefinitionId);
        if (definition.isSuspended()) {
            throw new WorkflowException("DEFINITION_ALREADY_SUSPENDED", HttpStatus.CONFLICT,
                    "流程定义已挂起: " + processDefinitionId);
        }
        repositoryService.suspendProcessDefinitionById(processDefinitionId, true, null);
    }

    public void activate(String processDefinitionId) {
        ProcessDefinition definition = requireDefinition(processDefinitionId);
        if (!definition.isSuspended()) {
            throw new WorkflowException("DEFINITION_NOT_SUSPENDED", HttpStatus.CONFLICT,
                    "流程定义当前不是挂起状态: " + processDefinitionId);
        }
        repositoryService.activateProcessDefinitionById(processDefinitionId, true, null);
    }

    private BpmnModel parse(String bpmnXml) {
        try {
            BpmnModel model = new BpmnXMLConverter()
                    .convertToBpmnModel(new StringStreamSource(bpmnXml), false, false);
            if (model.getMainProcess() == null) {
                throw new InvalidRequestException("BPMN 中找不到主流程定义");
            }
            boolean executable = model.getProcesses().stream().anyMatch(Process::isExecutable);
            if (!executable) {
                throw new InvalidRequestException("BPMN 中没有可执行的流程定义（isExecutable=\"true\"）");
            }
            return model;
        } catch (InvalidRequestException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidRequestException("BPMN 解析失败: " + e.getMessage(), e);
        }
    }

    private ProcessDefinition requireDefinition(String processDefinitionId) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(processDefinitionId)
                .singleResult();
        if (definition == null) {
            throw new ProcessDefinitionNotFoundException(processDefinitionId);
        }
        return definition;
    }
}