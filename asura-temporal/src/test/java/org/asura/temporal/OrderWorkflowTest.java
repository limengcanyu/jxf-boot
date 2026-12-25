package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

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

    /**
     * 活动线程里回写的状态。用同步 List 而不是 Mockito 的 verify：活动跑在 worker 线程，
     * 断言时工作流刚结束，按顺序记下更直观。
     */
    private final List<String> persistedStatuses = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
        OrderService orderService = mock(OrderService.class);
        doAnswer(invocation -> {
            persistedStatuses.add(invocation.getArgument(1));
            return null;
        }).when(orderService).updateStatus(anyString(), anyString(), any());

        testEnv = TestWorkflowEnvironment.newInstance();
        Worker worker = testEnv.newWorker(AsuraTemporalApplication.TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
        worker.registerActivitiesImplementations(new OrderActivityImpl(new PaymentClient(), orderService));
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
        // 终态 PAID 对了不等于过程对：少了 RISK_APPROVED 这一跳，审计日志里看不到"风控放行"，
        // 事后追责只剩"拒绝"和"超时"两种记录
        assertEquals(List.of("WAITING_RISK_APPROVAL", "RISK_APPROVED", "PROCESSING", "PAID"),
                persistedStatuses);
    }

    @Test
    void amountExactlyAtThresholdSkipsRiskApproval() {
        // 边界是「超过阈值才走风控」：写成 >= 会把等于阈值的单子也拦下来等审批
        OrderWorkflow workflow = start("order-at-threshold", PaymentClient.RISK_THRESHOLD);

        assertEquals("SUCCESS", resultOf(workflow));
        assertEquals("PAID", workflow.getStatus());
        assertEquals(List.of("PROCESSING", "PAID"), persistedStatuses);
    }

    @Test
    void paidOrderIsPersistedThroughEveryTransition() {
        OrderWorkflow workflow = start("order-persist", 99.0);

        assertEquals("SUCCESS", resultOf(workflow));

        // 落库是"工作流之外"的副作用：漏了它，GET /orders/{id} 永远只看到 CREATED
        assertEquals(List.of("PROCESSING", "PAID"), persistedStatuses);
    }

    @Test
    void riskRejectionIsPersistedWithReason() {
        OrderWorkflow workflow = start("order-risk-reject", 5000.0);

        workflow.approveRisk(false);

        assertEquals("FAILED", resultOf(workflow));
        assertEquals(List.of("WAITING_RISK_APPROVAL", "RISK_REJECTED"), persistedStatuses);
    }

    @Test
    void riskApprovalTimeoutIsPersistedAsRiskTimeout() {
        OrderWorkflow workflow = start("order-risk-timeout", 5000.0);

        // 推进工作流虚拟时间：30 分钟内没人审批 → RISK_TIMEOUT，而不是永远挂着
        awaitStatus(workflow, "WAITING_RISK_APPROVAL");
        testEnv.sleep(OrderWorkflowImpl.RISK_TIMEOUT.plusMinutes(1));

        assertEquals("FAILED", resultOf(workflow));
        assertEquals("RISK_TIMEOUT", workflow.getStatus());
        assertEquals(List.of("WAITING_RISK_APPROVAL", "RISK_TIMEOUT"), persistedStatuses);
    }

    @Test
    void refundConfirmationTimeoutIsPersistedAsRefundRejected() {
        OrderWorkflow workflow = start("order-fail-timeout", 99.0);

        awaitStatus(workflow, "WAITING_REFUND_CONFIRM");
        testEnv.sleep(OrderWorkflowImpl.REFUND_TIMEOUT.plusMinutes(1));

        assertEquals("FAILED", resultOf(workflow));
        assertEquals("REFUND_REJECTED", workflow.getStatus());
        assertEquals(List.of("PROCESSING", "WAITING_REFUND_CONFIRM", "REFUND_REJECTED"), persistedStatuses);
    }

    @Test
    void duplicateSignalsAreIgnored() {
        OrderWorkflow workflow = start("order-double-signal", 5000.0);

        awaitStatus(workflow, "WAITING_RISK_APPROVAL");
        workflow.approveRisk(true);
        // 审批人连点两下：第二个信号必须被 isCompleted 挡掉，不能抛 IllegalStateException
        workflow.approveRisk(true);

        assertEquals("SUCCESS", resultOf(workflow));
        assertEquals("PAID", workflow.getStatus());
    }

    @Test
    void statusPersistenceFailureDoesNotTurnPaidOrderIntoRefund() {
        // 落库活动本身彻底失败（比如库连不上）：状态回写是旁路，已经扣款成功的订单必须仍是 PAID，
        // 不能被异常带进退款分支
        try (TestWorkflowEnvironment env = TestWorkflowEnvironment.newInstance()) {
            String queue = "record-fail-queue";
            Worker worker = env.newWorker(queue);
            worker.registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
            worker.registerActivitiesImplementations(new RecordFailsActivity());
            env.start();

            OrderWorkflow workflow = env.getWorkflowClient().newWorkflowStub(OrderWorkflow.class,
                    WorkflowOptions.newBuilder()
                            .setTaskQueue(queue)
                            .setWorkflowId("wf-record-fail-" + UUID.randomUUID())
                            .build());
            WorkflowClient.start(workflow::processOrder, "order-ok", 99.0);

            assertEquals("SUCCESS", WorkflowStub.fromTyped(workflow).getResult(String.class));
            assertEquals("PAID", workflow.getStatus());
        }
    }

    @Test
    void refundConfirmationCallsRefundActivity() {
        try (TestWorkflowEnvironment env = TestWorkflowEnvironment.newInstance()) {
            String queue = "refund-record-queue";
            List<String> refunded = Collections.synchronizedList(new ArrayList<>());
            Worker worker = env.newWorker(queue);
            worker.registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
            worker.registerActivitiesImplementations(new RecordingActivity(refunded));
            env.start();

            OrderWorkflow workflow = env.getWorkflowClient().newWorkflowStub(OrderWorkflow.class,
                    WorkflowOptions.newBuilder()
                            .setTaskQueue(queue)
                            .setWorkflowId("wf-refund-record-" + UUID.randomUUID())
                            .build());
            WorkflowClient.start(workflow::processOrder, "order-refund-record", 99.0);

            workflow.confirmRefund(true);

            assertEquals("FAILED", WorkflowStub.fromTyped(workflow).getResult(String.class));
            // 状态推进到 REFUND_INITIATED 不代表真的去发起退款了：活动调用被删掉也照样能改状态
            assertEquals(List.of("order-refund-record"), refunded);
        }
    }

    /** 记录每次退款活动调用，其他行为与正常实现一致。 */
    private static final class RecordingActivity implements OrderActivity {

        private final List<String> refunded;

        private RecordingActivity(List<String> refunded) {
            this.refunded = refunded;
        }

        @Override
        public void initiateRefund(String orderId) {
            refunded.add(orderId);
        }

        @Override
        public String processPayment(String orderId, double amount) {
            throw new IllegalStateException("支付网关拒绝交易");
        }

        @Override
        public boolean validateOrder(String orderId) {
            return true;
        }

        @Override
        public void recordStatus(String orderId, String status, String reason) {
        }
    }

    /** 只有状态回写会炸，支付正常——用来验证"旁路失败不影响主流程"。 */
    private static final class RecordFailsActivity implements OrderActivity {

        @Override
        public void initiateRefund(String orderId) {
        }

        @Override
        public String processPayment(String orderId, double amount) {
            return "PAYMENT_SUCCESS";
        }

        @Override
        public boolean validateOrder(String orderId) {
            return true;
        }

        @Override
        public void recordStatus(String orderId, String status, String reason) {
            throw new IllegalStateException("database unavailable");
        }
    }

    @Test
    void duplicateRefundSignalsAreIgnored() {
        OrderWorkflow workflow = start("order-fail-double-refund", 99.0);

        awaitStatus(workflow, "WAITING_REFUND_CONFIRM");
        workflow.confirmRefund(true);
        workflow.confirmRefund(false);

        // 客服连点两次（甚至点了"确认"又点"拒绝"）：以第一个为准，第二个不能把 promise 再写一次
        assertEquals("FAILED", resultOf(workflow));
        assertEquals("REFUND_INITIATED", workflow.getStatus());
    }

    private String awaitStatus(OrderWorkflow workflow, String expected) {
        String current = null;
        for (int i = 0; i < 200; i++) {
            current = workflow.getStatus();
            if (expected.equals(current)) {
                return current;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("状态没有推进到 " + expected + "，当前是 " + current);
    }

    @Test
    void refundRejectionIsPersisted() {
        OrderWorkflow workflow = start("order-fail-persist", 99.0);

        workflow.confirmRefund(false);

        assertEquals("FAILED", resultOf(workflow));
        assertEquals(List.of("PROCESSING", "WAITING_REFUND_CONFIRM", "REFUND_REJECTED"), persistedStatuses);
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
