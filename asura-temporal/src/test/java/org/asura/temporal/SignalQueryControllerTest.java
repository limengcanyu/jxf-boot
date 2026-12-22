package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 信号与查询入口，不启 Spring。
 *
 * <p>这两个接口是"工作流卡在等人"时唯一的推进手段。最怕的是 signal 名字拼错——Temporal 不校验名字，
 * 发出去没人接，工作流一直挂着等到超时。所以每个都断言了信号名与参数。
 */
class SignalQueryControllerTest {

    private final WorkflowClient client = mock(WorkflowClient.class);
    private final WorkflowStub stub = mock(WorkflowStub.class);
    private final SignalQueryController controller = new SignalQueryController(client);

    @BeforeEach
    void setUp() {
        when(client.newUntypedWorkflowStub("wf-1")).thenReturn(stub);
    }

    @Test
    @DisplayName("确认退款：信号名与布尔值都要对上")
    void confirmRefundSignalsTrue() {
        ResponseEntity<String> result = controller.confirmRefund("wf-1", Map.of("confirm", true));

        verify(stub).signal("confirmRefund", true);
        assertThat(result.getBody()).isEqualTo("已发送 confirmRefund=true");
    }

    @Test
    @DisplayName("没传 confirm 时按 false 发，不能变成 null 传进工作流")
    void confirmRefundDefaultsToFalse() {
        controller.confirmRefund("wf-1", Map.of());

        verify(stub).signal("confirmRefund", false);
    }

    @Test
    @DisplayName("风控审批：信号名与布尔值都要对上")
    void approveRiskSignals() {
        ResponseEntity<String> result = controller.approveRisk("wf-1", Map.of("approve", true));

        verify(stub).signal("approveRisk", true);
        assertThat(result.getBody()).isEqualTo("已发送 approveRisk=true");
    }

    @Test
    @DisplayName("给不存在的工作流发退款信号同样 404")
    void unknownWorkflowRefundSignalIs404() {
        org.mockito.Mockito.doThrow(workflowNotFound("wf-1")).when(stub).signal("confirmRefund", true);

        ResponseEntity<String> res = controller.confirmRefund("wf-1", Map.of("confirm", true));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("查询不存在的工作流返回 404，不是 500")
    void unknownWorkflowQueryIs404() {
        when(stub.query("status", String.class)).thenThrow(workflowNotFound("wf-1"));

        ResponseEntity<String> res = controller.getStatus("wf-1");

        // 旧实现把 SDK 的 WorkflowNotFoundException 直接漏给 Spring → 500，
        // 运维会误以为服务挂了；实际只是 workflowId 打错
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("给不存在的工作流发信号返回 404")
    void unknownWorkflowSignalIs404() {
        org.mockito.Mockito.doThrow(workflowNotFound("wf-1")).when(stub).signal("approveRisk", true);

        ResponseEntity<String> res = controller.approveRisk("wf-1", Map.of("approve", true));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("查询状态透传工作流的返回值")
    void statusQueryReturnsWorkflowValue() {
        when(stub.query("status", String.class)).thenReturn("PAID");

        assertThat(controller.getStatus("wf-1").getBody()).isEqualTo("PAID");
        verify(stub).query(eq("status"), eq(String.class));
    }

    private static io.temporal.client.WorkflowNotFoundException workflowNotFound(String workflowId) {
        return new io.temporal.client.WorkflowNotFoundException(
                io.temporal.api.common.v1.WorkflowExecution.newBuilder().setWorkflowId(workflowId).build(),
                "workflow not found for ID: " + workflowId, null);
    }
}