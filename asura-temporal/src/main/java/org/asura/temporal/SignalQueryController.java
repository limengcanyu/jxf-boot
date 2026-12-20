package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowStub;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 工作流的信号与查询入口。
 *
 * <p>工作流停在"等风控审批"或"等退款确认"时，由这两个接口推进：
 * {@code POST /workflow/{workflowId}/signal/approveRisk}、{@code .../signal/confirmRefund}，
 * 以及 {@code GET /workflow/{workflowId}/query/status} 读当前状态。
 *
 * <p>三个接口对不存在的工作流必须回 404：Temporal SDK 抛的是
 * {@link WorkflowNotFoundException}（运行时异常），不接住就是 Spring 的 500。
 * 运维看到 500 会去查服务是不是挂了，实际只是 workflowId 打错或流程早已被清理——两种事故的排查方向完全不同。
 */
@RestController
@RequestMapping("/workflow")
public class SignalQueryController {

    private final WorkflowClient workflowClient;

    public SignalQueryController(WorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    /** 发送退款确认信号。 */
    @PostMapping("/{workflowId}/signal/confirmRefund")
    public ResponseEntity<String> confirmRefund(@PathVariable String workflowId,
                                                @RequestBody Map<String, Boolean> request) {
        Boolean confirm = request.get("confirm");
        WorkflowStub stub = workflowClient.newUntypedWorkflowStub(workflowId);
        try {
            stub.signal("confirmRefund", Boolean.TRUE.equals(confirm));
        } catch (WorkflowNotFoundException e) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok("已发送 confirmRefund=" + confirm);
    }

    /** 发送风控审批信号。 */
    @PostMapping("/{workflowId}/signal/approveRisk")
    public ResponseEntity<String> approveRisk(@PathVariable String workflowId,
                                              @RequestBody Map<String, Boolean> request) {
        Boolean approve = request.get("approve");
        WorkflowStub stub = workflowClient.newUntypedWorkflowStub(workflowId);
        try {
            stub.signal("approveRisk", Boolean.TRUE.equals(approve));
        } catch (WorkflowNotFoundException e) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok("已发送 approveRisk=" + approve);
    }

    /** 查询工作流当前状态。 */
    @GetMapping("/{workflowId}/query/status")
    public ResponseEntity<String> getStatus(@PathVariable String workflowId) {
        try {
            String status = workflowClient.newUntypedWorkflowStub(workflowId).query("status", String.class);
            return ResponseEntity.ok(status);
        } catch (WorkflowNotFoundException e) {
            return ResponseEntity.notFound().build();
        }
    }
}