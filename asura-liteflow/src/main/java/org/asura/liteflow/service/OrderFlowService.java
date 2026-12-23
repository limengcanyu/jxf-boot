package org.asura.liteflow.service;

import com.yomahub.liteflow.core.FlowExecutor;
import com.yomahub.liteflow.flow.LiteflowResponse;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.exception.FlowExecutionException;
import org.asura.liteflow.exception.OrderFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 下单流程入口，也是全模块唯一直接接触 {@link FlowExecutor} 的地方。
 * <p>
 * 组件不互相调用、也不自己执行链——编排全部交给 {@code config/flow.el.xml} 里的表达式。
 * 想让流程变更（加节点、改顺序、并行改串行），改规则文件即可，不用动 Java。
 */
@Service
public class OrderFlowService {

    /** 与 config/flow.el.xml 里的 chain 名保持一致 */
    public static final String ORDER_PLACE_CHAIN = "orderPlaceChain";

    private static final Logger log = LoggerFactory.getLogger(OrderFlowService.class);
    private static final DateTimeFormatter NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final FlowExecutor flowExecutor;

    public OrderFlowService(FlowExecutor flowExecutor) {
        this.flowExecutor = flowExecutor;
    }

    public PlaceOrderResult place(String skuId, int quantity, boolean vip, String couponCode) {
        String orderNo = "SO-" + LocalDateTime.now().format(NO_FORMAT)
                + "-" + ThreadLocalRandom.current().nextInt(1000, 9999);
        OrderContext context = new OrderContext(orderNo, skuId, quantity, vip, couponCode);

        long startNanos = System.nanoTime();
        // 第三个参数是上下文实例：组件里用 getContextBean(OrderContext.class) 取到的是同一个对象
        LiteflowResponse response = flowExecutor.execute2Resp(ORDER_PLACE_CHAIN, null, context);
        long costMillis = (System.nanoTime() - startNanos) / 1_000_000;

        if (!response.isSuccess()) {
            throw translate(response, orderNo);
        }
        log.info("下单完成 orderNo={} 应付={} 耗时={}ms steps={} 旁路失败={}",
                orderNo, context.getPayableAmount(), costMillis,
                context.getExecutedNodes(), context.getBypassFailures());
        return new PlaceOrderResult(
                orderNo,
                skuId,
                context.getSkuName(),
                quantity,
                context.getOriginalAmount(),
                context.getDiscountAmount(),
                context.getPayableAmount(),
                context.getExecutedNodes(),
                context.getBypassFailures(),
                costMillis);
    }

    /**
     * 把链的失败翻译成有语义的业务异常。
     * 业务异常原样抛出（保留 400/409 与附加字段）；其它异常包成 500，别让它变成"参数错误"。
     */
    private OrderFlowException translate(LiteflowResponse response, String orderNo) {
        Throwable cause = response.getCause();
        if (cause instanceof OrderFlowException business) {
            log.warn("下单失败 orderNo={} 原因={}", orderNo, business.getMessage());
            return business;
        }
        log.error("下单链路异常 orderNo={} chain={} message={}",
                orderNo, ORDER_PLACE_CHAIN, response.getMessage(), cause);
        return new FlowExecutionException(ORDER_PLACE_CHAIN, cause);
    }
}