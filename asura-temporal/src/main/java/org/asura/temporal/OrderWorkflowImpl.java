package org.asura.temporal;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.CompletablePromise;
import io.temporal.workflow.Workflow;

import java.time.Duration;

/**
 * 订单工作流实现。
 *
 * <p>状态机：{@code RUNNING → (WAITING_RISK_APPROVAL → RISK_APPROVED|RISK_REJECTED|RISK_TIMEOUT)
 * → PROCESSING → PAID}，支付失败则 {@code → WAITING_REFUND_CONFIRM → REFUND_INITIATED|REFUND_REJECTED}。
 *
 * <p>相比原实现修了三个实质问题：
 * <ul>
 *   <li>原来的 {@code Workflow.await(timeout, cond)} 忽略返回值，超时后直接 {@code promise.get()}
 *       会永久挂起工作流——现在超时即判定风控拒绝。</li>
 *   <li>原来用 {@code throw new RuntimeException("Payment failed")} 假装支付失败，工作流里永远是失败分支；
 *       现在真正调用 {@link OrderActivity#processPayment}，只有网关真的失败才进退款。</li>
 *   <li>活动默认重试策略是<b>无限次</b>，支付被拒会一直重试导致工作流卡死；现在显式限定重试次数。</li>
 * </ul>
 *
 * <p>注意：本类只能由 Temporal 的确定性运行时执行（{@code Workflow.newPromise()} 等 API 在普通线程
 * 直接抛异常），测试必须走 {@code TestWorkflowEnvironment}。
 */
public class OrderWorkflowImpl implements OrderWorkflow {

    /** 风控审批最长等待时间。 */
    static final Duration RISK_TIMEOUT = Duration.ofMinutes(30);

    /** 退款确认最长等待时间。 */
    static final Duration REFUND_TIMEOUT = Duration.ofMinutes(30);

    private final CompletablePromise<Boolean> riskApproval = Workflow.newPromise();
    private final CompletablePromise<Boolean> refundConfirmation = Workflow.newPromise();

    private final OrderActivity activity = Workflow.newActivityStub(OrderActivity.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofMinutes(5))
                    // 不设上限会导致支付失败被无限重试，工作流永远走不到退款分支
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(2)
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2.0)
                            .build())
                    .build());

    private String status = "RUNNING";

    @Override
    public String processOrder(String orderId, double amount) {
        try {
            if (amount > PaymentClient.RISK_THRESHOLD) {
                status = "WAITING_RISK_APPROVAL";
                boolean answered = Workflow.await(RISK_TIMEOUT, riskApproval::isCompleted);
                if (!answered || !Boolean.TRUE.equals(riskApproval.get())) {
                    status = answered ? "RISK_REJECTED" : "RISK_TIMEOUT";
                    return "FAILED";
                }
                status = "RISK_APPROVED";
            }

            status = "PROCESSING";
            activity.processPayment(orderId, amount);
            status = "PAID";
            return "SUCCESS";
        } catch (RuntimeException e) {
            // 支付网关失败（含活动重试耗尽后的 ActivityFailure）：转人工退款确认
            status = "WAITING_REFUND_CONFIRM";
            boolean answered = Workflow.await(REFUND_TIMEOUT, refundConfirmation::isCompleted);
            if (answered && Boolean.TRUE.equals(refundConfirmation.get())) {
                activity.initiateRefund(orderId);
                status = "REFUND_INITIATED";
            } else {
                status = "REFUND_REJECTED";
            }
            return "FAILED";
        }
    }

    @Override
    public void confirmRefund(boolean confirmed) {
        if (!refundConfirmation.isCompleted()) {
            refundConfirmation.complete(confirmed);
        }
    }

    @Override
    public void approveRisk(boolean approved) {
        if (!riskApproval.isCompleted()) {
            riskApproval.complete(approved);
        }
    }

    @Override
    public String getStatus() {
        return status;
    }
}
