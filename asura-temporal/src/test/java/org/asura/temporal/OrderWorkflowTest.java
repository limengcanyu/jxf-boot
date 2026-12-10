package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 订单工作流的测试，用 Temporal 官方的 {@link TestWorkflowEnvironment}（进程内测试服务）。
 *
 * <p>为什么不用 {@code @SpringBootTest}：{@link OrderWorkflowImpl} 依赖 {@code Workflow.await} /
 * {@code Workflow.newPromise} 这些只能在 Temporal 确定性运行时里跑的 API，普通线程调用直接抛异常；
 * 而起一个真实 temporal server 又太重。{@code TestWorkflowEnvironment} 在同一个 JVM 里跑内存版服务端，
 * 信号、查询、活动重试都是真实语义，不需要任何外部进程或容器。
 */
class OrderWorkflowTest {

    private TestWorkflowEnvironment testEnv;

    @BeforeEach
    void setUp() {
        testEnv = TestWorkflowEnvironment.newInstance();
        Worker worker = testEnv.newWorker(AsuraTemporalApplication.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
        worker.registerActivitiesImplementations(new OrderActivityImpl(new PaymentClient()));
        testEnv.start();
    }

    @AfterEach
    void tearDown() {
        testEnv.close();
    }

    @Test
    void smallOrderPaysDirectlyWithoutRiskApproval() {
        OrderWorkflow workflow = start("order-ok", 99.0);

        assertEquals("SUCCESS", resultOf(workflow));
        assertEquals("PAID", workflow.getStatus());
    }

    @Test
    void paymentFailureEntersRefundBranchAndCompletesAfterConfirmation() {
        OrderWorkflow workflow = start("order-fail-1", 99.0);

        workflow.confirmRefund(true);

        assertEquals("FAILED", resultOf(workflow));
        assertEquals("REFUND_INITIATED", workflow.getStatus(),
                "支付失败 + 确认退款后，状态应推进到 REFUND_INITIATED");
    }

    @Test
    void paymentFailureWithRefundRejectedStopsAtRefundRejected() {
        OrderWorkflow workflow = start("order-fail-2", 99.0);

        workflow.confirmRefund(false);

        assertEquals("FAILED", resultOf(workflow));
        assertEquals("REFUND_REJECTED", workflow.getStatus());
    }

    @Test
    void largeOrderRejectedByRiskNeverReachesPayment() {
        OrderWorkflow workflow = start("order-large-reject", 5000.0);

        workflow.approveRisk(false);

        assertEquals("FAILED", resultOf(workflow));
        assertEquals("RISK_REJECTED", workflow.getStatus());
    }

    @Test
    void largeOrderApprovedByRiskThenPays() {
        OrderWorkflow workflow = start("order-large-ok", 5000.0);

        workflow.approveRisk(true);

        assertEquals("SUCCESS", resultOf(workflow));
        assertEquals("PAID", workflow.getStatus());
    }

    private OrderWorkflow start(String orderId, double amount) {
        OrderWorkflow workflow = testEnv.getWorkflowClient().newWorkflowStub(OrderWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue(AsuraTemporalApplication.TASK_QUEUE)
                        .setWorkflowId("order-" + UUID.randomUUID())
                        .build());
        WorkflowClient.start(workflow::processOrder, orderId, amount);
        return workflow;
    }

    private String resultOf(OrderWorkflow workflow) {
        return WorkflowStub.fromTyped(workflow).getResult(String.class);
    }
}
