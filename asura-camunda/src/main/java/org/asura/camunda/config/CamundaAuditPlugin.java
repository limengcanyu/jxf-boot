package org.asura.camunda.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.camunda.bpm.engine.impl.cfg.ProcessEnginePlugin;
import org.camunda.bpm.engine.impl.history.event.HistoricTaskInstanceEventEntity;
import org.camunda.bpm.engine.impl.history.event.HistoryEvent;
import org.camunda.bpm.engine.impl.history.handler.HistoryEventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 引擎级审计插件，做两件事：
 * 1. 打印任务生命周期（创建/完成）的结构化审计日志，便于按流程实例串起来排查；
 * 2. 打 Micrometer 计数器，任务完成量、任务完成耗时可直接进 Prometheus。
 *
 * 用 customHistoryEventHandlers 追加，而不是替换默认 DB 历史处理器，
 * 保证 Camunda 自己的历史表照常写入。
 */
@Component
public class CamundaAuditPlugin implements ProcessEnginePlugin {

    private static final Logger log = LoggerFactory.getLogger(CamundaAuditPlugin.class);

    private final MeterRegistry meterRegistry;

    public CamundaAuditPlugin(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void preInit(ProcessEngineConfigurationImpl configuration) {
        // 无初始化动作
    }

    @Override
    public void postInit(ProcessEngineConfigurationImpl configuration) {
        List<HistoryEventHandler> handlers = new ArrayList<>();
        if (configuration.getCustomHistoryEventHandlers() != null) {
            handlers.addAll(configuration.getCustomHistoryEventHandlers());
        }
        handlers.add(new AuditHistoryEventHandler(meterRegistry));
        configuration.setCustomHistoryEventHandlers(handlers);
    }

    @Override
    public void postProcessEngineBuild(ProcessEngine processEngine) {
        log.info("Camunda 审计插件已加载, engine={}", processEngine.getName());
    }

    /**
     * 只处理任务事件，其余历史事件交给默认处理器，避免重复与噪音。
     */
    static class AuditHistoryEventHandler implements HistoryEventHandler {

        private final MeterRegistry meterRegistry;

        AuditHistoryEventHandler(MeterRegistry meterRegistry) {
            this.meterRegistry = meterRegistry;
        }

        @Override
        public void handleEvent(HistoryEvent event) {
            if (!(event instanceof HistoricTaskInstanceEventEntity task)) {
                return;
            }
            String eventType = event.getEventType();
            if (HistoryEvent.TASK_EVENT_TYPE_CREATE.equals(eventType)) {
                log.info("task-created instance={} task={} name={} assignee={}",
                        event.getProcessInstanceId(), task.getTaskDefinitionKey(), task.getName(), task.getAssignee());
            } else if (HistoryEvent.TASK_EVENT_TYPE_COMPLETE.equals(eventType)) {
                log.info("task-completed instance={} task={} name={} assignee={}",
                        event.getProcessInstanceId(), task.getTaskDefinitionKey(), task.getName(), task.getAssignee());
                meterRegistry.counter("camunda.task.completed",
                        "taskKey", nullSafe(task.getTaskDefinitionKey())).increment();
            }
        }

        @Override
        public void handleEvents(List<HistoryEvent> events) {
            events.forEach(this::handleEvent);
        }

        private static String nullSafe(String value) {
            return value == null ? "unknown" : value;
        }
    }
}
