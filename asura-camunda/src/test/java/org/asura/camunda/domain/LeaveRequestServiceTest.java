package org.asura.camunda.domain;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 业务单与流程的边界，不启 Spring、不连库。
 *
 * <p>三条主线：同一 businessKey 重复提交只启动一次流程（幂等）；启动后单据进 RUNNING；
 * 流程结束回调把单据置终态。前两条错了就是重复请假单 + 双流程，后一条错了就是单据永远停在 RUNNING。
 */
class LeaveRequestServiceTest {

    private final LeaveRequestRepository repository = mock(LeaveRequestRepository.class);
    private final RuntimeService runtimeService = mock(RuntimeService.class);
    private final LeaveRequestService service = new LeaveRequestService(repository, runtimeService);

    private static LeaveRequest requestWithId(String businessKey, long id) {
        LeaveRequest request = new LeaveRequest(businessKey, "rock", 2, "家里有事");
        ReflectionTestUtils.setField(request, "id", id);
        return request;
    }

    @BeforeEach
    void setUp() {
        when(repository.saveAndFlush(any(LeaveRequest.class))).thenAnswer(inv -> {
            LeaveRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 7L);
            return r;
        });
    }

    @Test
    @DisplayName("首次提交：落库 + 启动流程 + 单据转 RUNNING")
    void firstSubmitStartsProcess() {
        when(repository.findByBusinessKey("bk-1")).thenReturn(Optional.empty());
        ProcessInstance instance = mock(ProcessInstance.class);
        when(instance.getId()).thenReturn("pi-1");
        when(runtimeService.startProcessInstanceByKey(eq(LeaveRequestService.PROCESS_KEY), eq("bk-1"), anyMap()))
                .thenReturn(instance);

        LeaveRequestService.SubmitResult result =
                service.submit(new LeaveRequestService.SubmitCommand("bk-1", "rock", 2, "家里有事"));

        assertThat(result.idempotent()).isFalse();
        assertThat(result.processInstanceId()).isEqualTo("pi-1");
        assertThat(result.status()).isEqualTo("RUNNING");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        verify(runtimeService).startProcessInstanceByKey(eq(LeaveRequestService.PROCESS_KEY), eq("bk-1"), vars.capture());
        // 流程里要能拿到申请人、天数、业务单 id，审批人节点靠这些做判断
        assertThat(vars.getValue())
                .containsEntry("applicant", "rock")
                .containsEntry("leaveDays", 2)
                .containsEntry("leaveId", 7L);
    }

    @Test
    @DisplayName("同一 businessKey 再提交：幂等返回已有实例，不再启动流程")
    void duplicateSubmitIsIdempotent() {
        LeaveRequest existing = requestWithId("bk-1", 3L);
        existing.markRunning("pi-old");
        when(repository.findByBusinessKey("bk-1")).thenReturn(Optional.of(existing));

        LeaveRequestService.SubmitResult result =
                service.submit(new LeaveRequestService.SubmitCommand("bk-1", "rock", 2, "再来一次"));

        assertThat(result.idempotent()).isTrue();
        assertThat(result.processInstanceId()).isEqualTo("pi-old");
        assertThat(result.id()).isEqualTo(3L);
        verify(repository, never()).saveAndFlush(any(LeaveRequest.class));
        verify(runtimeService, never()).startProcessInstanceByKey(anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("并发重复提交：两个请求都过了存在性检查时，唯一键冲突翻成 409，不是 500")
    void concurrentDuplicateSubmitIsConflict() {
        when(repository.findByBusinessKey("bk-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(LeaveRequest.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry 'bk-1' for key 'uk_leave_business_key'"));

        assertThatThrownBy(() -> service.submit(new LeaveRequestService.SubmitCommand("bk-1", "rock", 2, "抢跑")))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_BUSINESS_KEY));
        verify(runtimeService, never()).startProcessInstanceByKey(anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("流程结束 approved=true：单据置 APPROVED")
    void finishApproved() {
        LeaveRequest request = requestWithId("bk-1", 3L);
        when(repository.findByBusinessKey("bk-1")).thenReturn(Optional.of(request));

        service.finish("bk-1", true);

        assertThat(request.getStatus()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("流程结束 approved=false：单据置 REJECTED")
    void finishRejected() {
        LeaveRequest request = requestWithId("bk-1", 3L);
        when(repository.findByBusinessKey("bk-1")).thenReturn(Optional.of(request));

        service.finish("bk-1", false);

        assertThat(request.getStatus()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("流程结束但业务单不存在：只记日志，不抛异常")
    void finishMissingRequestDoesNotThrow() {
        when(repository.findByBusinessKey("ghost")).thenReturn(Optional.empty());

        assertThatCode(() -> service.finish("ghost", true)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("按 businessKey 查得到：原样返回实体，不能返回 null")
    void getExistingReturnsEntity() {
        LeaveRequest existing = new LeaveRequest("BK-1", "rock", 2, "回家");
        when(repository.findByBusinessKey("BK-1")).thenReturn(Optional.of(existing));

        assertThat(service.getByBusinessKey("BK-1")).isSameAs(existing);
    }

    @Test
    @DisplayName("按 businessKey 查不到：抛 BizException(INSTANCE_NOT_FOUND)，由全局处理器转 404")
    void getMissingThrowsBizException() {
        when(repository.findByBusinessKey("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByBusinessKey("ghost"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSTANCE_NOT_FOUND);
    }
}