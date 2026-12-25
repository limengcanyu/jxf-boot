package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.exception.InvalidRequestException;
import org.asura.flowable.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.exception.ProcessInstanceNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.web.dto.ProcessInstanceView;
import org.asura.flowable.web.dto.StartProcessRequest;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.common.engine.api.FlowableObjectNotFoundException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.history.HistoricProcessInstanceQuery;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.runtime.ProcessInstanceBuilder;
import org.flowable.engine.runtime.ProcessInstanceQuery;
import org.flowable.variable.api.history.HistoricVariableInstance;
import org.flowable.variable.api.history.HistoricVariableInstanceQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程实例服务，不启动引擎。
 *
 * <p>贯穿全类的一条规则：已结束的流程要落到历史表，不能当成"不存在"。
 * 前端提交完马上刷新、或者审批结束回看详情，都会走到这条路径。
 */
class ProcessInstanceServiceTest {

    private final RuntimeService runtimeService = mock(RuntimeService.class);
    private final HistoryService historyService = mock(HistoryService.class);
    private final WorkflowViewConverter converter = mock(WorkflowViewConverter.class);
    private final ProcessInstanceService service =
            new ProcessInstanceService(runtimeService, historyService, converter);

    private ProcessInstanceQuery runtimeQuery;
    private HistoricProcessInstanceQuery historicQuery;

    private static ProcessInstance instance(boolean suspended) {
        ProcessInstance pi = mock(ProcessInstance.class);
        when(pi.isSuspended()).thenReturn(suspended);
        return pi;
    }

    @BeforeEach
    void setUp() {
        runtimeQuery = mock(ProcessInstanceQuery.class, RETURNS_SELF);
        historicQuery = mock(HistoricProcessInstanceQuery.class, RETURNS_SELF);
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
    }

    @Test
    @DisplayName("发起时业务变量与 initiator 一起带进去，businessKey 有值才设")
    void startMergesVariables() {
        ProcessInstanceBuilder builder = mock(ProcessInstanceBuilder.class, RETURNS_SELF);
        when(runtimeService.createProcessInstanceBuilder()).thenReturn(builder);
        ProcessInstance started = instance(false);
        when(builder.start()).thenReturn(started);
        ProcessInstanceView view = mock(ProcessInstanceView.class);
        when(converter.toView(started)).thenReturn(view);

        ProcessInstanceView result = service.start(new StartProcessRequest(
                "leave", "bz-1", "alice", Map.of("days", 3)));

        assertThat(result).isSameAs(view);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(builder).variables(vars.capture());
        assertThat(vars.getValue()).containsEntry("days", 3).containsEntry("initiator", "alice");
        verify(builder).businessKey("bz-1");
    }

    @Test
    @DisplayName("没有 businessKey / initiator 时不设这两个东西")
    void startWithoutOptionalFields() {
        ProcessInstanceBuilder builder = mock(ProcessInstanceBuilder.class, RETURNS_SELF);
        when(runtimeService.createProcessInstanceBuilder()).thenReturn(builder);
        ProcessInstance started = instance(false);
        when(builder.start()).thenReturn(started);

        service.start(new StartProcessRequest("leave", "  ", null, null));

        verify(builder, never()).businessKey(anyString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(builder).variables(vars.capture());
        assertThat(vars.getValue()).doesNotContainKey("initiator");
    }

    @Test
    @DisplayName("定义不存在 → 404；定义被挂起等启动失败 → 409 PROCESS_NOT_STARTABLE")
    void startTranslatesEngineFailures() {
        ProcessInstanceBuilder builder = mock(ProcessInstanceBuilder.class, RETURNS_SELF);
        when(runtimeService.createProcessInstanceBuilder()).thenReturn(builder);
        when(builder.start()).thenThrow(new FlowableObjectNotFoundException("no such definition"));
        assertThatThrownBy(() -> service.start(new StartProcessRequest("ghost", null, null, null)))
                .isInstanceOf(ProcessDefinitionNotFoundException.class)
                .hasMessageContaining("ghost");

        ProcessInstanceBuilder builder2 = mock(ProcessInstanceBuilder.class, RETURNS_SELF);
        when(runtimeService.createProcessInstanceBuilder()).thenReturn(builder2);
        when(builder2.start()).thenThrow(new FlowableException("definition is suspended"));
        assertThatThrownBy(() -> service.start(new StartProcessRequest("leave", null, null, null)))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("PROCESS_NOT_STARTABLE"));
    }

    @Test
    @DisplayName("查实例：运行中优先，其次历史，都没有才 404")
    void getFallsBackToHistory() {
        ProcessInstance running = instance(false);
        ProcessInstanceView runningView = mock(ProcessInstanceView.class);
        when(runtimeQuery.singleResult()).thenReturn(running);
        when(converter.toView(running)).thenReturn(runningView);

        assertThat(service.get("pi-1")).isSameAs(runningView);
        verify(converter).toView(running);

        when(runtimeQuery.singleResult()).thenReturn(null);
        HistoricProcessInstance historic = mock(HistoricProcessInstance.class);
        ProcessInstanceView historicView = mock(ProcessInstanceView.class);
        when(historicQuery.singleResult()).thenReturn(historic);
        when(converter.toView(historic)).thenReturn(historicView);

        assertThat(service.get("pi-1")).isSameAs(historicView);
        verify(converter).toView(historic);

        when(historicQuery.singleResult()).thenReturn(null);
        assertThatThrownBy(() -> service.get("pi-404"))
                .isInstanceOf(ProcessInstanceNotFoundException.class);
    }

    @Test
    @DisplayName("取变量：运行中读 runtime，已结束读历史变量表")
    void getVariablesFromRuntimeOrHistory() {
        ProcessInstance pi1 = instance(false);
        when(runtimeQuery.singleResult()).thenReturn(pi1);
        when(runtimeService.getVariables("pi-1")).thenReturn(Map.of("days", 3));

        assertThat(service.getVariables("pi-1")).containsEntry("days", 3);

        when(runtimeQuery.singleResult()).thenReturn(null);
        HistoricProcessInstance historic = mock(HistoricProcessInstance.class);
        when(historicQuery.singleResult()).thenReturn(historic);

        HistoricVariableInstanceQuery varQuery = mock(HistoricVariableInstanceQuery.class, RETURNS_SELF);
        when(historyService.createHistoricVariableInstanceQuery()).thenReturn(varQuery);
        HistoricVariableInstance v1 = mock(HistoricVariableInstance.class);
        when(v1.getVariableName()).thenReturn("approved");
        when(v1.getValue()).thenReturn(true);
        when(varQuery.list()).thenReturn(List.of(v1));

        assertThat(service.getVariables("pi-1")).containsEntry("approved", true);
    }

    @Test
    @DisplayName("实例不存在时取变量报 404")
    void getVariablesMissingInstance() {
        when(runtimeQuery.singleResult()).thenReturn(null);
        when(historicQuery.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.getVariables("pi-404"))
                .isInstanceOf(ProcessInstanceNotFoundException.class);
    }

    @Test
    @DisplayName("空变量 map 直接 400")
    void setVariablesRequiresNonEmpty() {
        assertThatThrownBy(() -> service.setVariables("pi-1", Map.of()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("variables");
        assertThatThrownBy(() -> service.setVariables("pi-1", null))
                .isInstanceOf(InvalidRequestException.class);
        verify(runtimeService, never()).setVariables(anyString(), any());
    }

    @Test
    @DisplayName("改变量只对运行中的实例生效，结束后操作报 409 而不是 404")
    void setVariablesOnFinishedInstance() {
        when(runtimeQuery.singleResult()).thenReturn(null);
        when(historicQuery.singleResult()).thenReturn(mock(HistoricProcessInstance.class));

        assertThatThrownBy(() -> service.setVariables("pi-1", Map.of("a", 1)))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("PROCESS_ALREADY_FINISHED"));

        ProcessInstance pi2 = instance(false);
        when(runtimeQuery.singleResult()).thenReturn(pi2);
        service.setVariables("pi-1", Map.of("a", 1));
        verify(runtimeService).setVariables(eq("pi-1"), eq(Map.of("a", 1)));
    }

    @Test
    @DisplayName("重复挂起 / 未挂起就激活都报 409")
    void suspendAndActivateGuardState() {
        ProcessInstance pi3 = instance(true);
        when(runtimeQuery.singleResult()).thenReturn(pi3);
        assertThatThrownBy(() -> service.suspend("pi-1"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("PROCESS_ALREADY_SUSPENDED"));
        verify(runtimeService, never()).suspendProcessInstanceById(anyString());

        ProcessInstance pi4 = instance(false);
        when(runtimeQuery.singleResult()).thenReturn(pi4);
        assertThatThrownBy(() -> service.activate("pi-1"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("PROCESS_NOT_SUSPENDED"));
        verify(runtimeService, never()).activateProcessInstanceById(anyString());
    }

    @Test
    @DisplayName("挂起与激活在正确状态下落到引擎")
    void suspendAndActivateHappyPath() {
        ProcessInstance pi5 = instance(false);
        when(runtimeQuery.singleResult()).thenReturn(pi5);
        service.suspend("pi-1");
        verify(runtimeService).suspendProcessInstanceById("pi-1");

        ProcessInstance pi6 = instance(true);
        when(runtimeQuery.singleResult()).thenReturn(pi6);
        service.activate("pi-1");
        verify(runtimeService).activateProcessInstanceById("pi-1");
    }

    @Test
    @DisplayName("终止时不填原因用默认文案，别把 null 写进历史")
    void terminateUsesDefaultReason() {
        ProcessInstance pi7 = instance(false);
        when(runtimeQuery.singleResult()).thenReturn(pi7);

        service.terminate("pi-1", "  ");
        verify(runtimeService).deleteProcessInstance("pi-1", "人工终止");

        service.terminate("pi-1", "重复提单");
        verify(runtimeService).deleteProcessInstance("pi-1", "重复提单");
    }

    @Test
    @DisplayName("对不存在的实例做挂起 → 404")
    void suspendMissingInstance() {
        when(runtimeQuery.singleResult()).thenReturn(null);
        when(historicQuery.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.suspend("pi-404"))
                .isInstanceOf(ProcessInstanceNotFoundException.class);
        verify(runtimeService, never()).suspendProcessInstanceById(anyString());
    }
}