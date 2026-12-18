package org.asura.camunda.process;

import org.asura.camunda.dto.ProcessInstanceView;
import org.asura.camunda.dto.StartProcessRequest;
import org.asura.camunda.exception.BizException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.PageResult;
import org.camunda.bpm.engine.HistoryService;
import org.camunda.bpm.engine.MismatchingMessageCorrelationException;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.history.HistoricProcessInstance;
import org.camunda.bpm.engine.history.HistoricProcessInstanceQuery;
import org.camunda.bpm.engine.runtime.MessageCorrelationResult;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.camunda.bpm.engine.runtime.ProcessInstanceQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 流程实例管理。
 *
 * 生产要点：
 * 1. 启动接口按 businessKey 幂等：同一业务单据重复提交不会产生第二个实例；
 * 2. 对外暴露的挂起/删除都是管理动作，需管理员权限，并写清楚原因；
 * 3. 查询统一分页，避免 list() 把整个运行实例表拉进内存。
 */
@Service
public class ProcessInstanceService {

    private static final Logger log = LoggerFactory.getLogger(ProcessInstanceService.class);

    private final RuntimeService runtimeService;
    private final HistoryService historyService;

    public ProcessInstanceService(RuntimeService runtimeService, HistoryService historyService) {
        this.runtimeService = runtimeService;
        this.historyService = historyService;
    }

    /**
     * 启动流程。businessKey 已经存在运行实例时直接返回已有实例（幂等）。
     * <p>
     * 幂等范围只覆盖<b>运行中</b>的实例：同一业务单在流程结束后重新发起是合法场景（再次请假、再次退货），
     * 要挡这种重复得靠业务表自己的唯一键（见 {@code LeaveRequest.businessKey}）。别指望这里当"全局去重"。
     */
    @Transactional
    public ProcessInstanceView start(StartProcessRequest request) {
        String key = request.processDefinitionKey();
        String businessKey = request.businessKey();
        Map<String, Object> variables = request.variables() == null ? Collections.emptyMap() : request.variables();

        if (businessKey != null && !businessKey.isBlank()) {
            Optional<ProcessInstance> existing = findRunningInstance(key, businessKey);
            if (existing.isPresent()) {
                log.info("流程实例已存在，幂等返回 businessKey={} instance={}", businessKey, existing.get().getId());
                return toView(existing.get());
            }
        }
        ProcessInstance instance = businessKey == null || businessKey.isBlank()
                ? runtimeService.startProcessInstanceByKey(key, variables)
                : runtimeService.startProcessInstanceByKey(key, businessKey, variables);
        log.info("流程已启动 key={} businessKey={} instance={}", key, businessKey, instance.getId());
        return toView(instance);
    }

    /**
     * 按消息名启动流程，对应 BPMN 里的 message start event（如订单系统的 orderCreated）。
     * 同样按 businessKey 幂等：同一条业务消息重复投递不会产生第二个实例。
     */
    @Transactional
    public ProcessInstanceView startByMessage(String messageName, String businessKey, Map<String, Object> variables) {
        Map<String, Object> vars = variables == null ? Collections.emptyMap() : variables;
        if (businessKey != null && !businessKey.isBlank()) {
            // 消息启动拿不到定义 key（消息订阅在 BPMN 里），只按 businessKey 判重
            Optional<ProcessInstance> existing = findRunningInstance(null, businessKey);
            if (existing.isPresent()) {
                log.info("消息对应实例已存在，幂等返回 message={} businessKey={} instance={}",
                        messageName, businessKey, existing.get().getId());
                return toView(existing.get());
            }
        }
        ProcessInstance instance;
        try {
            instance = businessKey == null || businessKey.isBlank()
                    ? runtimeService.startProcessInstanceByMessage(messageName, vars)
                    : runtimeService.startProcessInstanceByMessage(messageName, businessKey, vars);
        } catch (MismatchingMessageCorrelationException e) {
            // 没有流程订阅该消息：通常是流程未部署或消息名写错，转成 404 语义
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND, "message=" + messageName);
        }
        log.info("消息启动流程 message={} businessKey={} instance={}", messageName, businessKey, instance.getId());
        return toView(instance);
    }

    public PageResult<ProcessInstanceView> page(String definitionKey, String businessKey, Boolean active, int page, int size) {
        if (Boolean.FALSE.equals(active)) {
            HistoricProcessInstanceQuery query = historyService.createHistoricProcessInstanceQuery().finished();
            if (definitionKey != null && !definitionKey.isBlank()) {
                query.processDefinitionKey(definitionKey);
            }
            if (businessKey != null && !businessKey.isBlank()) {
                query.processInstanceBusinessKey(businessKey);
            }
            long total = query.count();
            List<HistoricProcessInstance> list = query.orderByProcessInstanceEndTime().desc()
                    .listPage(ProcessDefinitionService.offset(page, size), size);
            return PageResult.of(list, total, page, size, this::toView);
        }
        ProcessInstanceQuery query = runtimeService.createProcessInstanceQuery();
        if (definitionKey != null && !definitionKey.isBlank()) {
            query.processDefinitionKey(definitionKey);
        }
        if (businessKey != null && !businessKey.isBlank()) {
            query.processInstanceBusinessKey(businessKey);
        }
        long total = query.count();
        List<ProcessInstance> list = query.orderByProcessInstanceId().asc()
                .listPage(ProcessDefinitionService.offset(page, size), size);
        return PageResult.of(list, total, page, size, this::toView);
    }

    public ProcessInstanceView get(String instanceId) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery().processInstanceId(instanceId).singleResult();
        if (instance != null) {
            return toView(instance);
        }
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instanceId).singleResult();
        if (historic == null) {
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND, instanceId);
        }
        return toView(historic);
    }

    public Map<String, Object> variables(String instanceId) {
        requireRunning(instanceId);
        return runtimeService.getVariables(instanceId);
    }

    public void suspend(String instanceId) {
        requireRunning(instanceId);
        runtimeService.suspendProcessInstanceById(instanceId);
        log.warn("流程实例已挂起 id={}", instanceId);
    }

    public void activate(String instanceId) {
        requireRunning(instanceId);
        runtimeService.activateProcessInstanceById(instanceId);
        log.warn("流程实例已激活 id={}", instanceId);
    }

    @Transactional
    public void delete(String instanceId, String reason) {
        requireRunning(instanceId);
        runtimeService.deleteProcessInstance(instanceId, reason == null ? "manual-delete" : reason);
        log.warn("流程实例已删除 id={} reason={}", instanceId, reason);
    }

    /**
     * 管理动作（挂起/激活/删除、取变量）都必须先确认实例还在跑。
     *
     * <p>引擎对不存在的 id 是<b>静默成功</b>：{@code suspendProcessInstanceById("no-such")} 不抛异常、返回 200，
     * 调用方以为"已经挂起"，实际什么都没发生；删除同理，报成功但一条记录没删。
     * 运维脚本按返回码判结果时，这种假成功比报错更难查。
     */
    private ProcessInstance requireRunning(String instanceId) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(instanceId).singleResult();
        if (instance == null) {
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND, instanceId);
        }
        return instance;
    }

    /**
     * 消息事件：用于"外部系统推事件，流程继续走"的场景（如支付回调）。
     * <p>
     * {@code correlateWithResult()} 的两种失败要分开翻译，否则都是 500：
     * 无匹配（没有实例在等这条消息）是 404；匹配到多条（同一消息挂在多个实例上）是 409——
     * 后者多半是 businessKey 没带或业务单重复发起，必须让调用方带上更精确的关联键，不能替它随便挑一个。
     */
    @Transactional
    public void correlateMessage(String messageName, String businessKey, Map<String, Object> variables) {
        var correlation = runtimeService.createMessageCorrelation(messageName);
        if (businessKey != null && !businessKey.isBlank()) {
            correlation.processInstanceBusinessKey(businessKey);
        }
        if (variables != null && !variables.isEmpty()) {
            correlation.setVariables(variables);
        }
        MessageCorrelationResult result;
        try {
            result = correlation.correlateWithResult();
        } catch (MismatchingMessageCorrelationException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.toLowerCase().contains("more than one")) {
                throw new BizException(ErrorCode.MESSAGE_CORRELATION_AMBIGUOUS,
                        "message=" + messageName + " businessKey=" + businessKey);
            }
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND,
                    "message=" + messageName + " businessKey=" + businessKey);
        }
        if (result.getExecution() == null) {
            throw new BizException(ErrorCode.INSTANCE_NOT_FOUND, "message=" + messageName + " businessKey=" + businessKey);
        }
        log.info("消息已投递 message={} businessKey={}", messageName, businessKey);
    }

    public void broadcastSignal(String signalName, Map<String, Object> variables) {
        runtimeService.signalEventReceived(signalName, variables == null ? Collections.emptyMap() : variables);
        log.info("信号已广播 signal={}", signalName);
    }

    /**
     * 按 businessKey 找运行中的实例。
     * <p>
     * 用 {@link List} 而不是 {@code singleResult()}：幂等一旦曾经失效（老数据、手工改库），
     * 同一 businessKey 在库里留下两条运行实例，{@code singleResult()} 会抛
     * "Query return 2 results instead of max 1" → 被兜底成 500，把"数据脏了"报成"服务端坏了"。
     * 这里取第一条并 warn，幂等仍然生效；脏数据本身由运维清理。
     */
    private Optional<ProcessInstance> findRunningInstance(String definitionKey, String businessKey) {
        ProcessInstanceQuery query = runtimeService.createProcessInstanceQuery()
                .processInstanceBusinessKey(businessKey);
        if (definitionKey != null && !definitionKey.isBlank()) {
            query.processDefinitionKey(definitionKey);
        }
        List<ProcessInstance> found = query.list();
        if (found.size() > 1) {
            log.warn("同一 businessKey 存在多个运行实例，按最早一条幂等返回 businessKey={} count={}",
                    businessKey, found.size());
        }
        return found.stream().findFirst();
    }

    /**
     * 运行时实例对象不带流程定义 key 和开始时间，这两个字段从历史实例补齐。
     * 历史级别为 full 时，运行中实例同样存在于历史表。
     */
    private ProcessInstanceView toView(ProcessInstance instance) {
        HistoricProcessInstance historic = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(instance.getId())
                .singleResult();
        return new ProcessInstanceView(instance.getId(), instance.getProcessDefinitionId(),
                historic == null ? null : historic.getProcessDefinitionKey(), instance.getBusinessKey(),
                instance.isSuspended(), false,
                historic == null || historic.getStartTime() == null ? null : historic.getStartTime().toInstant(),
                null, null);
    }

    private ProcessInstanceView toView(HistoricProcessInstance instance) {
        return new ProcessInstanceView(instance.getId(), instance.getProcessDefinitionId(),
                instance.getProcessDefinitionKey(), instance.getBusinessKey(), false, true,
                instance.getStartTime() == null ? null : instance.getStartTime().toInstant(),
                instance.getEndTime() == null ? null : instance.getEndTime().toInstant(),
                instance.getDeleteReason());
    }
}
