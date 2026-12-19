package org.asura.flowable.service;

import org.asura.flowable.config.FlowableProperties;
import org.asura.flowable.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.engine.HistoryService;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.repository.ProcessDefinitionQuery;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.image.ProcessDiagramGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程图生成，引擎全部 mock。
 *
 * <p>两个必须钉住的失败语义：BPMN 缺图形信息时生成器抛 NPE，接口要回明确的 500 而不是裸异常；
 * 生成器返回 null 流时同样要给出可读错误，而不是在读流时 NPE。
 */
class ProcessDiagramServiceTest {

    private final RepositoryService repositoryService = mock(RepositoryService.class);
    private final RuntimeService runtimeService = mock(RuntimeService.class);
    private final HistoryService historyService = mock(HistoryService.class);
    private final ProcessEngine processEngine = mock(ProcessEngine.class);
    private final FlowableProperties properties = new FlowableProperties();

    private final ProcessDiagramService service = new ProcessDiagramService(
            repositoryService, runtimeService, historyService, processEngine, properties);

    private ProcessDefinitionQuery definitionQuery;
    private ProcessInstanceQuery instanceQuery;
    private HistoricProcessInstanceQuery historicQuery;
    private ProcessEngineConfiguration configuration;
    private ProcessDiagramGenerator generator;

    @BeforeEach
    void setUp() {
        definitionQuery = mock(ProcessDefinitionQuery.class, RETURNS_SELF);
        instanceQuery = mock(ProcessInstanceQuery.class, RETURNS_SELF);
        historicQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(definitionQuery);
        when(runtimeService.createProcessInstanceQuery()).thenReturn(instanceQuery);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);

        configuration = mock(ProcessEngineConfiguration.class);
        generator = mock(ProcessDiagramGenerator.class);
        when(processEngine.getProcessEngineConfiguration()).thenReturn(configuration);
        when(configuration.getProcessDiagramGenerator()).thenReturn(generator);
        when(configuration.getActivityFontName()).thenReturn("宋体");
        when(configuration.getLabelFontName()).thenReturn("宋体");
        when(configuration.getAnnotationFontName()).thenReturn("宋体");
        when(configuration.getClassLoader()).thenReturn(getClass().getClassLoader());
    }

    private void stubGeneratorReturning(InputStream stream) throws IOException {
        when(generator.generateDiagram(any(BpmnModel.class), anyString(), anyList(), anyList(),
                anyString(), anyString(), anyString(), any(), anyDouble(), anyBoolean()))
                .thenReturn(stream);
    }

    @Test
    @DisplayName("定义图：生成器返回的字节原样透出，不标高亮节点")
    void definitionDiagramRendersWithoutHighlights() throws IOException {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        BpmnModel model = new BpmnModel();
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(model);
        stubGeneratorReturning(new ByteArrayInputStream(new byte[]{1, 2, 3}));

        assertThat(service.definitionDiagram("pd-1")).containsExactly(1, 2, 3);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> highlighted = ArgumentCaptor.forClass(List.class);
        verify(generator).generateDiagram(eq(model), eq("png"), highlighted.capture(), anyList(),
                anyString(), anyString(), anyString(), any(), anyDouble(), anyBoolean());
        assertThat(highlighted.getValue()).isEmpty();
    }

    @Test
    @DisplayName("定义不存在、或定义存在但 BPMN 模型取不到，都是 404")
    void definitionDiagramMissing() {
        when(definitionQuery.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.definitionDiagram("ghost"))
                .isInstanceOf(ProcessDefinitionNotFoundException.class);

        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(null);

        assertThatThrownBy(() -> service.definitionDiagram("pd-1"))
                .isInstanceOf(ProcessDefinitionNotFoundException.class);
    }

    @Test
    @DisplayName("实例图：把当前活动节点传给生成器做高亮")
    void instanceDiagramHighlightsActiveActivities() throws IOException {
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getProcessDefinitionId()).thenReturn("pd-1");
        when(instanceQuery.singleResult()).thenReturn(instance);
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        BpmnModel model = new BpmnModel();
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(model);
        when(runtimeService.getActiveActivityIds("pi-1")).thenReturn(List.of("deptApprove"));
        stubGeneratorReturning(new ByteArrayInputStream(new byte[]{9}));

        assertThat(service.instanceDiagram("pi-1")).containsExactly(9);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> highlighted = ArgumentCaptor.forClass(List.class);
        verify(generator).generateDiagram(eq(model), eq("png"), highlighted.capture(), anyList(),
                anyString(), anyString(), anyString(), any(), anyDouble(), anyBoolean());
        assertThat(highlighted.getValue()).containsExactly("deptApprove");
    }

    @Test
    @DisplayName("实例不存在 → 404；实例在但定义查不到 → 404")
    void instanceDiagramMissing() {
        when(instanceQuery.singleResult()).thenReturn(null);
        when(historicQuery.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.instanceDiagram("ghost"))
                .isInstanceOf(ProcessInstanceNotFoundException.class);

        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getProcessDefinitionId()).thenReturn("pd-1");
        when(instanceQuery.singleResult()).thenReturn(instance);
        when(definitionQuery.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.instanceDiagram("pi-1"))
                .isInstanceOf(ProcessDefinitionNotFoundException.class);
    }

    @Test
    @DisplayName("已结束的实例不出 404：落到历史表取定义，出不带高亮的图")
    void instanceDiagramFallsBackToHistory() throws IOException {
        when(instanceQuery.singleResult()).thenReturn(null);
        HistoricProcessInstance historic = mock(HistoricProcessInstance.class);
        when(historic.getProcessDefinitionId()).thenReturn("pd-1");
        when(historicQuery.singleResult()).thenReturn(historic);
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        BpmnModel model = new BpmnModel();
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(model);
        stubGeneratorReturning(new ByteArrayInputStream(new byte[]{7}));

        assertThat(service.instanceDiagram("pi-done")).containsExactly(7);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> highlighted = ArgumentCaptor.forClass(List.class);
        verify(generator).generateDiagram(eq(model), eq("png"), highlighted.capture(), anyList(),
                anyString(), anyString(), anyString(), any(), anyDouble(), anyBoolean());
        assertThat(highlighted.getValue()).isEmpty();
        verify(runtimeService, never()).getActiveActivityIds(anyString());
    }

    @Test
    @DisplayName("生成器返回 null 流 → 500，提示检查 BPMNDiagram")
    void nullStreamBecomes500() throws IOException {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(new BpmnModel());
        stubGeneratorReturning(null);

        assertThatThrownBy(() -> service.definitionDiagram("pd-1"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> {
                    WorkflowException ex = (WorkflowException) e;
                    assertThat(ex.getCode()).isEqualTo("DIAGRAM_GENERATION_FAILED");
                    assertThat(ex.getStatus().value()).isEqualTo(500);
                    assertThat(ex.getMessage()).contains("BPMNDiagram");
                });
    }

    @Test
    @DisplayName("生成器抛 NPE（BPMN 缺图形信息）也包成 500，不把裸 NPE 抛出去")
    void runtimeExceptionBecomes500() throws IOException {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(new BpmnModel());
        when(generator.generateDiagram(any(BpmnModel.class), anyString(), anyList(), anyList(),
                anyString(), anyString(), anyString(), any(), anyDouble(), anyBoolean()))
                .thenThrow(new NullPointerException("flowNodeGraphicInfo is null"));

        assertThatThrownBy(() -> service.definitionDiagram("pd-1"))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("flowNodeGraphicInfo is null");
    }

    @Test
    @DisplayName("读流时 IOException 同样包成 500")
    void ioExceptionOnReadBecomes500() throws IOException {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn("pd-1");
        when(definitionQuery.singleResult()).thenReturn(definition);
        when(repositoryService.getBpmnModel("pd-1")).thenReturn(new BpmnModel());

        InputStream broken = mock(InputStream.class);
        when(broken.readAllBytes()).thenThrow(new IOException("pipe broken"));
        stubGeneratorReturning(broken);

        assertThatThrownBy(() -> service.definitionDiagram("pd-1"))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("pipe broken");
    }
}