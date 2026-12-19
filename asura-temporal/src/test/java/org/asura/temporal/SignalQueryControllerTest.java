package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
        String result = controller.confirmRefund("wf-1", Map.of("confirm", true));

        verify(stub).signal("confirmRefund", true);
        assertThat(result).isEqualTo("已发送 confirmRefund=true");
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
        String result = controller.approveRisk("wf-1", Map.of("approve", true));

        verify(stub).signal("approveRisk", true);
        assertThat(result).isEqualTo("已发送 approveRisk=true");
    }

    @Test
    @DisplayName("查询状态透传工作流的返回值")
    void statusQueryReturnsWorkflowValue() {
        when(stub.query("status", String.class)).thenReturn("PAID");

        assertThat(controller.getStatus("wf-1")).isEqualTo("PAID");
        verify(stub).query(eq("status"), eq(String.class));
    }
}