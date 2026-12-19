package org.asura.temporal;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface OrderActivity {
    @ActivityMethod
    void initiateRefund(String orderId);

    @ActivityMethod
    String processPayment(String orderId, double amount);

    @ActivityMethod
    boolean validateOrder(String orderId);

    /**
     * 把订单状态回写到 {@code order_info}。
     *
     * <p>工作流本身不碰数据库（确定性约束 + 事务边界），状态必须通过活动落库，
     * 否则 {@code GET /orders/{orderId}} 永远只会看到创建时的 {@code CREATED}。
     */
    @ActivityMethod
    void recordStatus(String orderId, String status, String reason);
}
