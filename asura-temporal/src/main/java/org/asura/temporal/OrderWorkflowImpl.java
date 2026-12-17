package org.asura.temporal;

import io.temporal.activity.ActivityOptions;
import io.temporal.failure.ActivityFailure;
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

    /**
     * 状态回写走独立的 activity stub，且只试一次：落库是旁路，重试只会让工作流在原地空转，
     * 数据库真挂了应该让人去修库，而不是让订单卡在"处理中"。
     */
    private final OrderActivity statusActivity = Workflow.newActivityStub(OrderActivity.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofSeconds(10))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build())
                    .build());

    private String status = "RUNNING";

    @Override
    public String processOrder(String orderId, double amount) {
        try {
            if (amount > PaymentClient.RISK_THRESHOLD) {
                transition(orderId, "WAITING_RISK_APPROVAL", null);
                boolean answered = Workflow.await(RISK_TIMEOUT, riskApproval::isCompleted);
                if (!answered || !Boolean.TRUE.equals(riskApproval.get())) {
                    transition(orderId, answered ? "RISK_REJECTED" : "RISK_TIMEOUT",
                            answered ? "风控审核未通过" : "风控审批超时");
                    return "FAILED";
                }
                transition(orderId, "RISK_APPROVED", null);
            }

            transition(orderId, "PROCESSING", null);
            activity.processPayment(orderId, amount);
            transition(orderId, "PAID", null);
            return "SUCCESS";
        } catch (RuntimeException e) {
            // 支付网关失败（含活动重试耗尽后的 ActivityFailure）：转人工退款确认
            transition(orderId, "WAITING_REFUND_CONFIRM", describe(e));
            boolean answered = Workflow.await(REFUND_TIMEOUT, refundConfirmation::isCompleted);
            if (answered && Boolean.TRUE.equals(refundConfirmation.get())) {
                activity.initiateRefund(orderId);
                transition(orderId, "REFUND_INITIATED", null);
            } else {
                transition(orderId, "REFUND_REJECTED", answered ? "人工拒绝退款" : "退款确认超时");
            }
            return "FAILED";
        }
    }

    /**
     * 改内存状态 + 回写数据库，一处完成。
     *
     * <p>先改内存再落库：query 立刻能看到新状态，不被数据库延迟拖住。落库本身失败只记日志——
     * 活动实现已经吞了业务异常，这里再兜一层引擎层的超时/调度失败，防止"写库超时"被当成支付失败。
     */
    private void transition(String orderId, String newStatus, String reason) {
        this.status = newStatus;
        try {
            statusActivity.recordStatus(orderId, newStatus, reason);
        } catch (ActivityFailure e) {
            // 状态回写失败不影响主流程，query 接口仍能读到内存里的状态
        }
    }

    /** 异常消息进 {@code reason} 列（VARCHAR(255)），超长直接截断，避免落库报 Data too long。 */
    static String describe(RuntimeException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() > 200 ? message.substring(0, 200) : message;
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
