package org.asura.camunda.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.camunda.bpm.engine.impl.history.event.HistoricTaskInstanceEventEntity;
import org.camunda.bpm.engine.impl.history.event.HistoryEvent;
import org.camunda.bpm.engine.impl.history.handler.HistoryEventHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审计插件：只追加 handler 不替换默认 DB handler；任务完成才打点，其它事件不打。
 */
class CamundaAuditPluginTest {

    @Test
    @DisplayName("postInit：原有 handler 保留，审计 handler 追加在末尾")
    void postInitAppendsWithoutDroppingExisting() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        CamundaAuditPlugin plugin = new CamundaAuditPlugin(meterRegistry);
        ProcessEngineConfigurationImpl configuration = mock(ProcessEngineConfigurationImpl.class);
        HistoryEventHandler existing = mock(HistoryEventHandler.class);
        when(configuration.getCustomHistoryEventHandlers()).thenReturn(new ArrayList<>(List.of(existing)));

        plugin.postInit(configuration);

        verify(configuration).setCustomHistoryEventHandlers(org.mockito.ArgumentMatchers.argThat(handlers ->
                handlers.size() == 2 && handlers.getFirst() == existing));
    }

    @Test
    @DisplayName("postInit：原来为 null 时也能建列表")
    void postInitHandlesNullList() {
        CamundaAuditPlugin plugin = new CamundaAuditPlugin(mock(MeterRegistry.class));
        ProcessEngineConfigurationImpl configuration = mock(ProcessEngineConfigurationImpl.class);
        when(configuration.getCustomHistoryEventHandlers()).thenReturn(null);

        plugin.postInit(configuration);

        verify(configuration).setCustomHistoryEventHandlers(org.mockito.ArgumentMatchers.argThat(h -> h.size() == 1));
    }

    @Test
    @DisplayName("preInit 无动作；postProcessEngineBuild 只读引擎名，不抛异常")
    void lifecycleHooks() {
        CamundaAuditPlugin plugin = new CamundaAuditPlugin(mock(MeterRegistry.class));
        plugin.preInit(mock(ProcessEngineConfigurationImpl.class));
        ProcessEngine engine = mock(ProcessEngine.class);
        when(engine.getName()).thenReturn("default");

        plugin.postProcessEngineBuild(engine);

        verify(engine).getName();
    }

    @Test
    @DisplayName("任务完成事件：打 camunda.task.completed 计数器，taskKey 取任务定义 key")
    void completedTaskIncrementsCounter() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        Counter counter = mock(Counter.class);
        when(meterRegistry.counter("camunda.task.completed", "taskKey", "manager-approve")).thenReturn(counter);
        CamundaAuditPlugin.AuditHistoryEventHandler handler = new CamundaAuditPlugin.AuditHistoryEventHandler(meterRegistry);
        HistoricTaskInstanceEventEntity event = taskEvent(HistoryEvent.TASK_EVENT_TYPE_COMPLETE, "manager-approve");

        handler.handleEvent(event);

        verify(counter).increment();
    }

    @Test
    @DisplayName("任务创建事件：只记日志，不打完成计数")
    void createdTaskDoesNotIncrement() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        CamundaAuditPlugin.AuditHistoryEventHandler handler = new CamundaAuditPlugin.AuditHistoryEventHandler(meterRegistry);

        handler.handleEvent(taskEvent(HistoryEvent.TASK_EVENT_TYPE_CREATE, "manager-approve"));

        verify(meterRegistry, never()).counter(any(String.class), any(String[].class));
    }

    @Test
    @DisplayName("非任务事件与非 create/complete 事件都被忽略")
    void otherEventsIgnored() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        CamundaAuditPlugin.AuditHistoryEventHandler handler = new CamundaAuditPlugin.AuditHistoryEventHandler(meterRegistry);

        handler.handleEvent(mock(HistoryEvent.class));
        handler.handleEvent(taskEvent("update", "x"));

        verify(meterRegistry, never()).counter(any(String.class), any(String[].class));
    }

    @Test
    @DisplayName("taskDefinitionKey 为 null 时计数器 tag 用 unknown")
    void nullTaskKeyFallsBackToUnknown() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        Counter counter = mock(Counter.class);
        when(meterRegistry.counter("camunda.task.completed", "taskKey", "unknown")).thenReturn(counter);
        CamundaAuditPlugin.AuditHistoryEventHandler handler = new CamundaAuditPlugin.AuditHistoryEventHandler(meterRegistry);

        handler.handleEvent(taskEvent(HistoryEvent.TASK_EVENT_TYPE_COMPLETE, null));

        verify(counter).increment();
    }

    @Test
    @DisplayName("handleEvents 批量转发，逐条按类型处理")
    void handleEventsDelegatesEach() {
        MeterRegistry meterRegistry = mock(MeterRegistry.class);
        Counter counter = mock(Counter.class);
        when(meterRegistry.counter("camunda.task.completed", "taskKey", "approve")).thenReturn(counter);
        CamundaAuditPlugin.AuditHistoryEventHandler handler = new CamundaAuditPlugin.AuditHistoryEventHandler(meterRegistry);

        handler.handleEvents(List.of(
                taskEvent(HistoryEvent.TASK_EVENT_TYPE_COMPLETE, "approve"),
                taskEvent(HistoryEvent.TASK_EVENT_TYPE_CREATE, "approve")));

        verify(counter).increment();
        assertThat(counter).isNotNull();
    }

    private static HistoricTaskInstanceEventEntity taskEvent(String eventType, String taskDefinitionKey) {
        HistoricTaskInstanceEventEntity event = mock(HistoricTaskInstanceEventEntity.class);
        when(event.getEventType()).thenReturn(eventType);
        when(event.getTaskDefinitionKey()).thenReturn(taskDefinitionKey);
        when(event.getProcessInstanceId()).thenReturn("pi-1");
        when(event.getName()).thenReturn("经理审批");
        return event;
    }
}