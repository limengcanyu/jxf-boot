package org.asura.camunda.domain;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 业务与流程的边界示例。
 *
 * 关键点：
 * 1. 业务单写入与流程启动在同一个事务里，任一失败整体回滚，不会出现"单据在、流程没起来"；
 * 2. businessKey 幂等：重复提交直接返回已有流程实例，不重复启动；
 * 3. 流程结束时由 BPMN 的 execution listener 回调 {@link #finish}，业务状态由流程驱动更新。
 */
@Service
public class LeaveRequestService {

    public static final String PROCESS_KEY = "leaveApproval";
    private static final Logger log = LoggerFactory.getLogger(LeaveRequestService.class);

    private final LeaveRequestRepository repository;
    private final RuntimeService runtimeService;

    public LeaveRequestService(LeaveRequestRepository repository, RuntimeService runtimeService) {
        this.repository = repository;
        this.runtimeService = runtimeService;
    }

    public record SubmitCommand(String businessKey, String applicant, int leaveDays, String reason) {
    }

    public record SubmitResult(Long id, String businessKey, String processInstanceId, String status, boolean idempotent) {
    }

    @Transactional
    public SubmitResult submit(SubmitCommand command) {
        Optional<LeaveRequest> existing = repository.findByBusinessKey(command.businessKey());
        if (existing.isPresent()) {
            LeaveRequest request = existing.get();
            log.info("业务单已存在，幂等返回 businessKey={} instance={}", request.getBusinessKey(), request.getProcessInstanceId());
            return new SubmitResult(request.getId(), request.getBusinessKey(), request.getProcessInstanceId(),
                    request.getStatus(), true);
        }

        LeaveRequest request;
        try {
            // saveAndFlush：唯一键冲突必须在这里就炸出来。留到事务提交时才发现，
            // 流程实例已经跟着启动了，异常却只能落在 commit 阶段，调用方看到的是 500 而不是"已提交过"。
            request = repository.saveAndFlush(
                    new LeaveRequest(command.businessKey(), command.applicant(), command.leaveDays(), command.reason()));
        } catch (DataIntegrityViolationException e) {
            // 两个请求同时通过了上面的存在性检查，唯一约束是最后一道防线：这里必须翻成 409，
            // 否则并发重复提交收到的是"系统繁忙"，用户会直接重试，再撞一次。
            log.warn("业务单并发重复提交，唯一键冲突 businessKey={}", command.businessKey());
            throw new BizException(ErrorCode.DUPLICATE_BUSINESS_KEY, command.businessKey());
        }

        Map<String, Object> variables = new HashMap<>();
        variables.put("applicant", command.applicant());
        variables.put("leaveDays", command.leaveDays());
        variables.put("leaveId", request.getId());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                PROCESS_KEY, command.businessKey(), variables);
        request.markRunning(instance.getId());
        log.info("请假流程已启动 businessKey={} instance={} days={}",
                command.businessKey(), instance.getId(), command.leaveDays());
        return new SubmitResult(request.getId(), request.getBusinessKey(), instance.getId(), request.getStatus(), false);
    }

    /**
     * 由流程结束事件回调，切换业务单据终态。
     * 该回调跟随流程引擎当前事务传播：引擎回滚则业务状态一并回滚，保证两侧一致。
     */
    @Transactional
    public void finish(String businessKey, boolean approved) {
        repository.findByBusinessKey(businessKey).ifPresentOrElse(request -> {
            request.finish(approved);
            log.info("请假单状态更新 businessKey={} status={}", businessKey, request.getStatus());
        }, () -> log.warn("流程结束但业务单不存在 businessKey={}", businessKey));
    }

    @Transactional(readOnly = true)
    public LeaveRequest getByBusinessKey(String businessKey) {
        return repository.findByBusinessKey(businessKey)
                .orElseThrow(() -> new BizException(ErrorCode.INSTANCE_NOT_FOUND, businessKey));
    }
}
