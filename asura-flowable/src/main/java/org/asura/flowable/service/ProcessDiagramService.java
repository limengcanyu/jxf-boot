package org.asura.flowable.service;

import org.asura.flowable.config.FlowableProperties;
import org.asura.flowable.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.image.ProcessDiagramGenerator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 生成流程图片。
 *
 * <p>两个坑已经踩过，写在实现里：
 * <ul>
 *   <li>BPMN 缺少 {@code <bpmndi:BPMNDiagram>} 图形信息时，生成器抛
 *       {@code NullPointerException: flowNodeGraphicInfo is null}，所以接口必须给出明确的 500 而不是裸 NPE；</li>
 *   <li>输入流不关会泄漏，读完必须 close。</li>
 * </ul>
 */
@Service
public class ProcessDiagramService {

    private static final String DIAGRAM_FORMAT = "png";

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final HistoryService historyService;
    private final ProcessEngine processEngine;
    private final FlowableProperties properties;

    public ProcessDiagramService(RepositoryService repositoryService,
                                 RuntimeService runtimeService,
                                 HistoryService historyService,
                                 ProcessEngine processEngine,
                                 FlowableProperties properties) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.historyService = historyService;
        this.processEngine = processEngine;
        this.properties = properties;
    }

    /** 流程定义图，不标节点状态。 */
    public byte[] definitionDiagram(String processDefinitionId) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(processDefinitionId)
                .singleResult();
        if (definition == null) {
            throw new ProcessDefinitionNotFoundException(processDefinitionId);
        }
        return render(bpmnModel(definition), List.of());
    }

    /**
     * 实例图：运行中的高亮当前节点；已结束的实例和 {@code get} 一样落到历史表查，
     * 出定义图（没有停留节点）。只查运行时表的话审批结束回看详情，页面上的图就变成 404
     * "流程实例不存在"，和实例本身还能查到前后矛盾。
     */
    public byte[] instanceDiagram(String processInstanceId) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        String processDefinitionId;
        List<String> highLightedActivities;
        if (instance != null) {
            processDefinitionId = instance.getProcessDefinitionId();
            highLightedActivities = runtimeService.getActiveActivityIds(processInstanceId);
        } else {
            HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                    .processInstanceId(processInstanceId)
                    .singleResult();
            if (historic == null) {
                throw new ProcessInstanceNotFoundException(processInstanceId);
            }
            processDefinitionId = historic.getProcessDefinitionId();
            highLightedActivities = List.of();
        }
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(processDefinitionId)
                .singleResult();
        if (definition == null) {
            throw new ProcessDefinitionNotFoundException(processDefinitionId);
        }
        return render(bpmnModel(definition), highLightedActivities);
    }

    private BpmnModel bpmnModel(ProcessDefinition definition) {
        BpmnModel model = repositoryService.getBpmnModel(definition.getId());
        if (model == null) {
            throw new ProcessDefinitionNotFoundException(definition.getId());
        }
        return model;
    }

    private byte[] render(BpmnModel model, List<String> highLightedActivities) {
        ProcessEngineConfiguration configuration = processEngine.getProcessEngineConfiguration();
        ProcessDiagramGenerator generator = configuration.getProcessDiagramGenerator();
        try (InputStream stream = generator.generateDiagram(
                model,
                DIAGRAM_FORMAT,
                highLightedActivities,
                List.of(),
                configuration.getActivityFontName(),
                configuration.getLabelFontName(),
                configuration.getAnnotationFontName(),
                configuration.getClassLoader(),
                properties.getDiagram().getScaleFactor(),
                true)) {
            if (stream == null) {
                throw new WorkflowException("DIAGRAM_GENERATION_FAILED", HttpStatus.INTERNAL_SERVER_ERROR,
                        "流程图片生成失败：引擎没有返回内容，检查 BPMN 是否包含 BPMNDiagram 图形信息");
            }
            return stream.readAllBytes();
        } catch (IOException e) {
            throw new WorkflowException("DIAGRAM_GENERATION_FAILED", HttpStatus.INTERNAL_SERVER_ERROR,
                    "流程图片生成失败: " + e.getMessage(), e);
        } catch (WorkflowException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new WorkflowException("DIAGRAM_GENERATION_FAILED", HttpStatus.INTERNAL_SERVER_ERROR,
                    "流程图片生成失败: " + e.getMessage(), e);
        }
    }
}