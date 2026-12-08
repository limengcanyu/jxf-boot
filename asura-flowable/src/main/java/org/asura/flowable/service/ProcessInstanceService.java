package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.service.exception.InvalidRequestException;
import org.asura.flowable.service.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.service.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.service.exception.WorkflowException;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.StartProcessRequest;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.common.engine.api.FlowableObjectNotFoundException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceBuilder;
import org.flowable.variable.api.history.HistoricVariableInstance;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流程实例的发起与生命周期管理。
 */
@Service
public class ProcessInstanceService {

    private static final String VARIABLE_INITIATOR = "initiator";

    private final RuntimeService runtimeService;
    private final HistoryService historyService;
    private final WorkflowViewConverter converter;

    public ProcessInstanceService(RuntimeService runtimeService,
                                  HistoryService historyService,
                                  WorkflowViewConverter converter) {
        this.runtimeService = runtimeService;
        this.historyService = historyService;
        this.converter = converter;
    }

    public ProcessInstanceView start(StartProcessRequest request) {
        Map<String, Object> variables = new LinkedHashMap<>();
        if (request.variables() != null) {
            variables.putAll(request.variables());
        }
        if (StringUtils.hasText(request.initiator())) {
            variables.put(VARIABLE_INITIATOR, request.initiator());
        }

        ProcessInstanceBuilder builder = runtimeService.createProcessInstanceBuilder()
                .processDefinitionKey(request.processDefinitionKey())
                .variables(variables);
        if (StringUtils.hasText(request.businessKey())) {
            builder.businessKey(request.businessKey());
        }

        try {
            return converter.toView(builder.start());
        } catch (FlowableObjectNotFoundException e) {
            throw new ProcessDefinitionNotFoundException(request.processDefinitionKey());
        } catch (FlowableException e) {
            // 定义被挂起、条件表达式写错等都落在这里。挂起是业务上"暂时不能发起"，不是参数错。
            throw new WorkflowException("PROCESS_NOT_STARTABLE", HttpStatus.CONFLICT,
                    "流程无法发起: " + e.getMessage(), e);
        }
    }

    /**
     * 查询实例。运行中的走运行时表，已结束的必须落到历史表——只查运行时表的话，
     * 流程一结束接口就报"实例不存在"，前端刚提交完再刷新就 404。
     */
    public ProcessInstanceView get(String processInstanceId) {
        ProcessInstance running = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (running != null) {
            return converter.toView(running);
        }
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (historic != null) {
            return converter.toView(historic);
        }
        throw new ProcessInstanceNotFoundException(processInstanceId);
    }

    public Map<String, Object> getVariables(String processInstanceId) {
        if (runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult() != null) {
            return runtimeService.getVariables(processInstanceId);
        }
        if (historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult() == null) {
            throw new ProcessInstanceNotFoundException(processInstanceId);
        }
        Map<String, Object> variables = new LinkedHashMap<>();
        for (HistoricVariableInstance variable : historyService.createHistoricVariableInstanceQuery()
                .processInstanceId(processInstanceId)
                .list()) {
            variables.put(variable.getVariableName(), variable.getValue());
        }
        return variables;
    }

    public void setVariables(String processInstanceId, Map<String, Object> variables) {
        if (variables == null || variables.isEmpty()) {
            throw new InvalidRequestException("variables 不能为空");
        }
        requireRunning(processInstanceId);
        runtimeService.setVariables(processInstanceId, variables);
    }

    public void suspend(String processInstanceId) {
        ProcessInstance instance = requireRunning(processInstanceId);
        if (instance.isSuspended()) {
            throw new WorkflowException("PROCESS_ALREADY_SUSPENDED", HttpStatus.CONFLICT,
                    "流程实例已处于挂起状态: " + processInstanceId);
        }
        runtimeService.suspendProcessInstanceById(processInstanceId);
    }

    public void activate(String processInstanceId) {
        ProcessInstance instance = requireRunning(processInstanceId);
        if (!instance.isSuspended()) {
            throw new WorkflowException("PROCESS_NOT_SUSPENDED", HttpStatus.CONFLICT,
                    "流程实例当前不是挂起状态: " + processInstanceId);
        }
        runtimeService.activateProcessInstanceById(processInstanceId);
    }

    public void terminate(String processInstanceId, String reason) {
        requireRunning(processInstanceId);
        runtimeService.deleteProcessInstance(processInstanceId,
                StringUtils.hasText(reason) ? reason : "人工终止");
    }

    /**
     * 要求实例仍在运行：不存在抛 404，已结束抛 409。
     * 结束的实例不能挂起/改变量，但错误应该是"状态不对"而不是"找不到"。
     */
    private ProcessInstance requireRunning(String processInstanceId) {
        ProcessInstance running = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (running != null) {
            return running;
        }
        if (historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult() == null) {
            throw new ProcessInstanceNotFoundException(processInstanceId);
        }
        throw new WorkflowException("PROCESS_ALREADY_FINISHED", HttpStatus.CONFLICT,
                "流程实例已结束，不能再操作: " + processInstanceId);
    }
}