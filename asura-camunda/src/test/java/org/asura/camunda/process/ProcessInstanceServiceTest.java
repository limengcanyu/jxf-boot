package org.asura.camunda.process;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.PageResult;
import org.asura.camunda.dto.ProcessInstanceView;
import org.asura.camunda.dto.StartProcessRequest;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.MismatchingMessageCorrelationException;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.camunda.bpm.engine.history.HistoricProcessInstanceQuery;
import org.camunda.bpm.engine.runtime.Execution;
import org.camunda.bpm.engine.runtime.MessageCorrelationBuilder;
import org.camunda.bpm.engine.runtime.MessageCorrelationResult;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.runtime.ProcessInstanceQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 流程实例服务：幂等启动、消息启动、分页（运行/已结束）、变量、挂起激活删除、消息关联与信号。
 * 用 mock 的 Query（RETURNS_SELF）钉住链式调用，不启引擎。
 */
class ProcessInstanceServiceTest {

    private RuntimeService runtimeService;
    private HistoryService historyService;
    private ProcessInstanceService service;

    @BeforeEach
    void setUp() {
        runtimeService = mock(RuntimeService.class);
        historyService = mock(HistoryService.class);
        service = new ProcessInstanceService(runtimeService, historyService);
    }

    @Test
    @DisplayName("启动：businessKey 已有实例时幂等返回，不再 start")
    void startIsIdempotentByBusinessKey() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        ProcessInstance existing = instance("pi-1", "leaveApproval:1:1", "BK-1");
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.list()).thenReturn(List.of(existing));
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);

        ProcessInstanceView view = service.start(new StartProcessRequest("leaveApproval", "BK-1", Map.of("a", 1)));

        assertThat(view.id()).isEqualTo("pi-1");
        assertThat(view.businessKey()).isEqualTo("BK-1");
        assertThat(view.definitionKey()).isNull();
        verify(runtimeService, never()).startProcessInstanceByKey(anyString(), anyString(), org.mockito.ArgumentMatchers.<Map<String, Object>>any());
    }

    @Test
    @DisplayName("启动：同一 businessKey 有两条运行实例时取第一条幂等返回，不能因为 singleResult 抛异常变 500")
    void startToleratesDuplicateRunningInstances() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        ProcessInstance first = instance("pi-a", "leaveApproval:1:1", "BK-DUP");
        ProcessInstance second = instance("pi-b", "leaveApproval:1:1", "BK-DUP");
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.list()).thenReturn(List.of(first, second));
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);

        ProcessInstanceView view = service.start(new StartProcessRequest("leaveApproval", "BK-DUP", Map.of()));

        assertThat(view.id()).isEqualTo("pi-a");
        verify(runtimeService, never()).startProcessInstanceByKey(anyString(), anyString(), org.mockito.ArgumentMatchers.<Map<String, Object>>any());
    }

    @Test
    @DisplayName("启动：definitionKey 为空白时不下推过滤条件（幂等范围放宽到该 businessKey 的所有流程）")
    void startWithBlankDefinitionKeySkipsFilter() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.list()).thenReturn(List.of());
        ProcessInstance created = instance("pi-blank", "leaveApproval:1:1", "BK-BLANK");
        when(runtimeService.startProcessInstanceByKey(eq("  "), eq("BK-BLANK"),
                org.mockito.ArgumentMatchers.<Map<String, Object>>any())).thenReturn(created);
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);

        ProcessInstanceView view = service.start(new StartProcessRequest("  ", "BK-BLANK", Map.of()));

        assertThat(view.id()).isEqualTo("pi-blank");
        verify(query, never()).processDefinitionKey(anyString());
    }

    @Test
    @DisplayName("启动：没有 businessKey 走两参重载，变量为 null 时用空 Map")
    void startWithoutBusinessKey() {
        ProcessInstance created = instance("pi-2", "orderProcess:1:1", null);
        when(runtimeService.startProcessInstanceByKey("orderProcess", Map.<String, Object>of())).thenReturn(created);
        HistoricProcessInstance historic = historic("pi-2");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        ProcessInstanceView view = service.start(new StartProcessRequest("orderProcess", " ", null));

        assertThat(view.id()).isEqualTo("pi-2");
        verify(runtimeService).startProcessInstanceByKey("orderProcess", Map.<String, Object>of());
    }

    @Test
    @DisplayName("启动：带 businessKey 走三参重载，并从历史补齐 key 与开始时间")
    void startWithBusinessKeyUsesHistoricDetails() {
        ProcessInstance created = instance("pi-3", "leaveApproval:1:1", "BK-3");
        ProcessInstanceQuery runtimeQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        when(runtimeQuery.list()).thenReturn(List.of());
        when(runtimeService.startProcessInstanceByKey(eq("leaveApproval"), eq("BK-3"), org.mockito.ArgumentMatchers.<Map<String, Object>>any())).thenReturn(created);
        HistoricProcessInstance historic = historic("pi-3");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        ProcessInstanceView view = service.start(new StartProcessRequest("leaveApproval", "BK-3", Map.of()));

        assertThat(view.definitionKey()).isEqualTo("leaveApproval");
        assertThat(view.startTime()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    @DisplayName("消息启动：没有订阅者时翻成 404，不把引擎异常透给前端")
    void startByMessageWithoutSubscriber() {
        when(runtimeService.startProcessInstanceByMessage("orderCreated", Map.of()))
                .thenThrow(new MismatchingMessageCorrelationException("no subscription"));

        assertThatThrownBy(() -> service.startByMessage("orderCreated", null, null))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("消息启动：幂等命中时不发消息")
    void startByMessageIdempotent() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        ProcessInstance existing = instance("pi-4", "orderProcess:1:1", "ORD-1");
        when(query.list()).thenReturn(List.of(existing));
        HistoricProcessInstance historic = historic("pi-4");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        ProcessInstanceView view = service.startByMessage("orderCreated", "ORD-1", Map.of("x", 1));

        assertThat(view.id()).isEqualTo("pi-4");
        verify(runtimeService, never()).startProcessInstanceByMessage(anyString(), anyString(), any());
        // 消息启动拿不到定义 key：判重只能按 businessKey，一旦把 null 塞进 processDefinitionKey，
        // 引擎会按"定义 key 为 null"过滤，幂等直接失效（同一条消息能建出两个实例）
        verify(query, never()).processDefinitionKey(org.mockito.ArgumentMatchers.isNull());
        verify(query, never()).processDefinitionKey(anyString());
    }

    @Test
    @DisplayName("消息启动：没有 businessKey 走两参重载，变量 null 用空 Map")
    void startByMessageWithoutBusinessKey() {
        ProcessInstance created = instance("pi-5b", "orderProcess:1:1", null);
        when(runtimeService.startProcessInstanceByMessage("orderCreated", Map.<String, Object>of()))
                .thenReturn(created);
        HistoricProcessInstance historic = historic("pi-5b");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        ProcessInstanceView view = service.startByMessage("orderCreated", " ", null);

        assertThat(view.id()).isEqualTo("pi-5b");
        verify(runtimeService).startProcessInstanceByMessage("orderCreated", Map.<String, Object>of());
    }

    @Test
    @DisplayName("消息启动：带 businessKey 走三参重载")
    void startByMessageWithBusinessKey() {
        ProcessInstanceQuery runtimeQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        when(runtimeQuery.singleResult()).thenReturn(null);
        ProcessInstance created = instance("pi-5", "orderProcess:1:1", "ORD-2");
        when(runtimeService.startProcessInstanceByMessage(eq("orderCreated"), eq("ORD-2"),
                org.mockito.ArgumentMatchers.<Map<String, Object>>any())).thenReturn(created);
        HistoricProcessInstance historic = historic("pi-5");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        ProcessInstanceView view = service.startByMessage("orderCreated", "ORD-2", Map.of());

        assertThat(view.id()).isEqualTo("pi-5");
    }

    @Test
    @DisplayName("分页：active=false 查历史已结束实例，并按结束时间倒序")
    void pageFinishedInstances() {
        HistoricProcessInstanceQuery query = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        HistoricProcessInstance ended = historic("pi-6");
        when(query.listPage(0, 10)).thenReturn(List.of(ended));

        PageResult<ProcessInstanceView> result = service.page("leaveApproval", "BK-6", false, 1, 10);

        assertThat(result.total()).isEqualTo(1);
        assertThat(result.items().getFirst().ended()).isTrue();
        verify(query).finished();
        verify(query).processDefinitionKey("leaveApproval");
        verify(query).processInstanceBusinessKey("BK-6");
    }

    @Test
    @DisplayName("分页：active=true 查运行实例；过滤条件为空时都不加")
    void pageRunningInstances() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.count()).thenReturn(2L);
        ProcessInstance running = instance("pi-7", "leaveApproval:1:1", "BK-7");
        when(query.listPage(0, 20)).thenReturn(List.of(running));
        HistoricProcessInstance historic = historic("pi-7");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        PageResult<ProcessInstanceView> result = service.page(null, " ", true, 1, 20);

        assertThat(result.total()).isEqualTo(2);
        assertThat(result.items().getFirst().ended()).isFalse();
        verify(query, never()).processDefinitionKey(anyString());
        verify(query, never()).processInstanceBusinessKey(anyString());
    }

    @Test
    @DisplayName("get：运行中优先；运行中没有再查历史；都没有则 404")
    void getFallsBackToHistory() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(query.singleResult()).thenReturn(null, null, null);
        HistoricProcessInstance ended = historic("pi-8");
        when(historicQuery.singleResult()).thenReturn(ended, (HistoricProcessInstance) null);

        assertThat(service.get("pi-8").ended()).isTrue();
        assertThatThrownBy(() -> service.get("missing"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("分页：运行实例带过滤条件时下推 definitionKey 与 businessKey")
    void pageRunningWithFilters() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.count()).thenReturn(1L);
        ProcessInstance running = instance("pi-10", "leaveApproval:1:1", "BK-10");
        when(query.listPage(0, 10)).thenReturn(List.of(running));
        HistoricProcessInstance historic = historic("pi-10");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(historic);

        PageResult<ProcessInstanceView> result = service.page("leaveApproval", "BK-10", null, 1, 10);

        assertThat(result.items()).hasSize(1);
        verify(query).processDefinitionKey("leaveApproval");
        verify(query).processInstanceBusinessKey("BK-10");
        verify(query).orderByProcessInstanceId();
    }

    @Test
    @DisplayName("视图补齐：历史里查不到时定义 key 与开始时间为 null；历史时间缺失同样为 null")
    void viewFillsMissingHistoricFields() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        ProcessInstance running = instance("pi-11", "leaveApproval:1:1", "BK-11");
        when(query.singleResult()).thenReturn(running);
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(null);

        ProcessInstanceView withoutHistoric = service.get("pi-11");
        assertThat(withoutHistoric.definitionKey()).isNull();
        assertThat(withoutHistoric.startTime()).isNull();

        when(query.singleResult()).thenReturn(null);
        HistoricProcessInstance bare = mock(HistoricProcessInstance.class);
        when(bare.getId()).thenReturn("pi-12");
        when(bare.getProcessDefinitionId()).thenReturn("leaveApproval:1:1");
        when(bare.getProcessDefinitionKey()).thenReturn("leaveApproval");
        when(bare.getBusinessKey()).thenReturn("BK-12");
        when(historicQuery.singleResult()).thenReturn(bare);

        ProcessInstanceView ended = service.get("pi-12");
        assertThat(ended.ended()).isTrue();
        assertThat(ended.startTime()).isNull();
        assertThat(ended.endTime()).isNull();
    }

    @Test
    @DisplayName("变量：实例存在才取；不存在 404")
    void variablesRequireRunningInstance() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        ProcessInstance running = instance("pi-9", "leaveApproval:1:1", "BK-9");
        when(query.singleResult()).thenReturn(running, (ProcessInstance) null);
        when(runtimeService.getVariables("pi-9")).thenReturn(Map.of("applicant", "alice"));

        assertThat(service.variables("pi-9")).containsEntry("applicant", "alice");
        assertThatThrownBy(() -> service.variables("missing")).isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("挂起/激活/删除：实例在跑才执行，删除原因缺省为 manual-delete")
    void lifecycle() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        ProcessInstance running = instance("pi-1", "leaveApproval:1:1", "BK-1");
        when(query.singleResult()).thenReturn(running);

        service.suspend("pi-1");
        service.activate("pi-1");
        service.delete("pi-1", null);
        service.delete("pi-1", "数据错误");

        verify(runtimeService).suspendProcessInstanceById("pi-1");
        verify(runtimeService).activateProcessInstanceById("pi-1");
        verify(runtimeService).deleteProcessInstance("pi-1", "manual-delete");
        verify(runtimeService).deleteProcessInstance("pi-1", "数据错误");
    }

    @Test
    @DisplayName("挂起/激活/删除不存在的实例：404，绝不把引擎的假成功当成功返回")
    void lifecycleRejectsMissingInstance() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.suspend("ghost"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
        assertThatThrownBy(() -> service.activate("ghost")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.delete("ghost", "误删")).isInstanceOf(BizException.class);

        verify(runtimeService, never()).suspendProcessInstanceById(anyString());
        verify(runtimeService, never()).activateProcessInstanceById(anyString());
        verify(runtimeService, never()).deleteProcessInstance(anyString(), anyString());
    }

    @Test
    @DisplayName("消息关联：没有 execution 说明没有匹配实例，404")
    void correlateMessageWithoutMatch() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        MessageCorrelationResult result = mock(MessageCorrelationResult.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenReturn(result);
        when(result.getExecution()).thenReturn(null);

        assertThatThrownBy(() -> service.correlateMessage("paymentReceived", "ORD-1", Map.of()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("消息关联：匹配到多个实例是 409（缺关联键），不是 500")
    void correlateMessageAmbiguousIsConflict() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenThrow(new MismatchingMessageCorrelationException(
                "Cannot correlate message 'paymentReceived': More than one matching process instance found"));

        assertThatThrownBy(() -> service.correlateMessage("paymentReceived", null, Map.of()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.MESSAGE_CORRELATION_AMBIGUOUS));
    }

    @Test
    @DisplayName("消息关联：引擎报无匹配也翻成 404，不透 500")
    void correlateMessageNoMatchFromEngineIsNotFound() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenThrow(new MismatchingMessageCorrelationException(
                "Cannot correlate message 'paymentReceived': No process definition or execution matches the parameters"));

        assertThatThrownBy(() -> service.correlateMessage("paymentReceived", "ORD-9", Map.of()))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("消息关联：带 businessKey 与变量时都设到 builder 上")
    void correlateMessageSetsBusinessKeyAndVariables() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        MessageCorrelationResult result = mock(MessageCorrelationResult.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenReturn(result);
        when(result.getExecution()).thenReturn(mock(Execution.class));

        service.correlateMessage("paymentReceived", "ORD-2", Map.of("paid", true));

        verify(builder).processInstanceBusinessKey("ORD-2");
        verify(builder).setVariables(Map.of("paid", true));
    }

    @Test
    @DisplayName("消息关联：businessKey 为空、变量为空时都不设")
    void correlateMessageSkipsEmptyInputs() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        MessageCorrelationResult result = mock(MessageCorrelationResult.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenReturn(result);
        when(result.getExecution()).thenReturn(mock(Execution.class));

        service.correlateMessage("paymentReceived", " ", Map.of());

        verify(builder, never()).processInstanceBusinessKey(anyString());
        verify(builder, never()).setVariables(any());
    }

    @Test
    @DisplayName("信号广播：变量为 null 时传空 Map，不抛 NPE")
    void broadcastSignalWithNullVariables() {
        service.broadcastSignal("refresh", null);

        verify(runtimeService).signalEventReceived("refresh", Map.of());
    }

    @Test
    @DisplayName("启动：businessKey 为 null 时既不做幂等查询，也不把 null 传给引擎")
    void startWithNullBusinessKey() {
        ProcessInstance created = instance("pi-20", "orderProcess:1:1", null);
        when(runtimeService.startProcessInstanceByKey("orderProcess", Map.<String, Object>of())).thenReturn(created);
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);

        ProcessInstanceView view = service.start(new StartProcessRequest("orderProcess", null, null));

        assertThat(view.id()).isEqualTo("pi-20");
        verify(runtimeService, never()).createProcessInstanceQuery();
    }

    @Test
    @DisplayName("分页：空白 definitionKey/businessKey 当成没填，运行态和历史态都不下推条件")
    void pageTreatsBlankFiltersAsAbsent() {
        ProcessInstanceQuery runtimeQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        when(runtimeQuery.listPage(0, 5)).thenReturn(List.of());
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.listPage(0, 5)).thenReturn(List.of());

        service.page("  ", "  ", null, 1, 5);
        service.page("  ", "  ", false, 1, 5);

        verify(runtimeQuery, never()).processDefinitionKey(anyString());
        verify(runtimeQuery, never()).processInstanceBusinessKey(anyString());
        verify(historicQuery, never()).processDefinitionKey(anyString());
        verify(historicQuery, never()).processInstanceBusinessKey(anyString());
    }

    @Test
    @DisplayName("分页：历史态与运行态在过滤条件为 null 时都不下推")
    void pageWithNullFiltersInBothBranches() {
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.listPage(0, 5)).thenReturn(List.of());
        ProcessInstanceQuery runtimeQuery = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(runtimeQuery);
        when(runtimeQuery.listPage(0, 5)).thenReturn(List.of());

        service.page(null, null, false, 1, 5);
        service.page(null, null, null, 1, 5);

        verify(historicQuery, never()).processDefinitionKey(anyString());
        verify(historicQuery, never()).processInstanceBusinessKey(anyString());
        verify(runtimeQuery, never()).processDefinitionKey(anyString());
        verify(runtimeQuery, never()).processInstanceBusinessKey(anyString());
    }

    @Test
    @DisplayName("运行中实例：历史行存在但开始时间为 null 时，开始时间给 null 而不是 NPE")
    void runningViewWithHistoricButNoStartTime() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        ProcessInstance running = instance("pi-22", "leaveApproval:1:1", "BK-22");
        when(query.singleResult()).thenReturn(running);
        HistoricProcessInstance bare = mock(HistoricProcessInstance.class);
        when(bare.getProcessDefinitionKey()).thenReturn("leaveApproval");
        when(bare.getStartTime()).thenReturn(null);
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(bare);

        ProcessInstanceView view = service.get("pi-22");

        assertThat(view.definitionKey()).isEqualTo("leaveApproval");
        assertThat(view.startTime()).isNull();
    }

    @Test
    @DisplayName("消息关联：变量为 null 时不设 setVariables")
    void correlateMessageWithNullVariables() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        MessageCorrelationResult result = mock(MessageCorrelationResult.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenReturn(result);
        when(result.getExecution()).thenReturn(mock(Execution.class));

        service.correlateMessage("paymentReceived", "ORD-3", null);

        verify(builder).processInstanceBusinessKey("ORD-3");
        verify(builder, never()).setVariables(any());
    }

    @Test
    @DisplayName("消息关联：引擎异常没有 message 时不 NPE，仍按无匹配翻 404")
    void correlateMessageWithNullEngineMessage() {
        MessageCorrelationBuilder builder = mock(MessageCorrelationBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createMessageCorrelation("paymentReceived")).thenReturn(builder);
        when(builder.correlateWithResult()).thenThrow(new MismatchingMessageCorrelationException((String) null));

        assertThatThrownBy(() -> service.correlateMessage("paymentReceived", null, null))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INSTANCE_NOT_FOUND));
    }

    @Test
    @DisplayName("信号广播：带变量时原样透传")
    void broadcastSignalWithVariables() {
        service.broadcastSignal("refresh", Map.of("force", true));

        verify(runtimeService).signalEventReceived("refresh", Map.of("force", true));
    }

    @Test
    @DisplayName("历史视图：结束时间与删除原因原样带出")
    void historicViewKeepsEndTimeAndDeleteReason() {
        ProcessInstanceQuery query = mock(ProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(runtimeService.createProcessInstanceQuery()).thenReturn(query);
        when(query.singleResult()).thenReturn(null);
        HistoricProcessInstance ended = historic("pi-21");
        when(ended.getEndTime()).thenReturn(Date.from(Instant.parse("2026-01-02T00:00:00Z")));
        when(ended.getDeleteReason()).thenReturn("manual-delete");
        HistoricProcessInstanceQuery historicQuery = mock(HistoricProcessInstanceQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(historyService.createHistoricProcessInstanceQuery()).thenReturn(historicQuery);
        when(historicQuery.singleResult()).thenReturn(ended);

        ProcessInstanceView view = service.get("pi-21");

        assertThat(view.endTime()).isEqualTo(Instant.parse("2026-01-02T00:00:00Z"));
        assertThat(view.deleteReason()).isEqualTo("manual-delete");
    }

    private static ProcessInstance instance(String id, String definitionId, String businessKey) {
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getId()).thenReturn(id);
        when(instance.getProcessDefinitionId()).thenReturn(definitionId);
        when(instance.getBusinessKey()).thenReturn(businessKey);
        when(instance.isSuspended()).thenReturn(false);
        return instance;
    }

    private static HistoricProcessInstance historic(String id) {
        HistoricProcessInstance historic = mock(HistoricProcessInstance.class);
        when(historic.getId()).thenReturn(id);
        when(historic.getProcessDefinitionId()).thenReturn("leaveApproval:1:1");
        when(historic.getProcessDefinitionKey()).thenReturn("leaveApproval");
        when(historic.getBusinessKey()).thenReturn("BK-1");
        when(historic.getStartTime()).thenReturn(Date.from(Instant.parse("2026-01-01T00:00:00Z")));
        when(historic.getDurationInMillis()).thenReturn(60_000L);
        return historic;
    }
}