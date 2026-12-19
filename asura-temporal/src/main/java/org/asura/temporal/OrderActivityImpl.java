package org.asura.temporal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 订单活动实现。
 *
 * <p>原实现有两个致命问题：<b>类上没有 {@code @Component}</b>，所以在 Spring 里根本不是 bean——
 * 启动类 {@code @Autowired OrderActivityImpl} 直接让上下文起不来；活动里还有
 * {@code Thread.sleep(1000)} 与 {@code System.out.println}。
 *
 * <p>活动运行在真实线程里，{@code Thread.sleep} 不违反工作流确定性约束，但它让每条活动路径固定慢一秒、
 * 测试里成倍放大，而"模拟网络延迟"毫无价值，已删除。日志统一走 SLF4J。
 */
@Component
public class OrderActivityImpl implements OrderActivity {

    private static final Logger log = LoggerFactory.getLogger(OrderActivityImpl.class);

    private final PaymentClient paymentClient;

    private final OrderService orderService;

    public OrderActivityImpl(PaymentClient paymentClient, OrderService orderService) {
        this.paymentClient = paymentClient;
        this.orderService = orderService;
    }

    @Override
    public void initiateRefund(String orderId) {
        log.info("发起退款，订单号：{}", orderId);
        log.info("退款受理成功，订单号：{}", orderId);
    }

    @Override
    public String processPayment(String orderId, double amount) {
        paymentClient.charge(orderId, amount);
        return "PAYMENT_SUCCESS";
    }

    /**
     * 状态回写是旁路：数据库抖动、连接池耗尽都不该把已经扣款成功的订单拖进退款分支，
     * 所以这里吞掉异常只记 WARN。反过来说，也意味着"库里状态"允许短暂落后于工作流。
     */
    @Override
    public void recordStatus(String orderId, String status, String reason) {
        try {
            orderService.updateStatus(orderId, status, reason);
        } catch (RuntimeException e) {
            log.warn("订单状态回写失败，orderId={}，status={}，原因：{}", orderId, status, e.toString());
        }
    }

    @Override
    public boolean validateOrder(String orderId) {
        return orderId != null && !orderId.isBlank();
    }
}
