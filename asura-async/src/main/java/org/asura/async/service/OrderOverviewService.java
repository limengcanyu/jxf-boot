package org.asura.async.service;

import org.asura.async.config.AsyncProperties;
import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.OrderOverview;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
import org.asura.async.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * 订单概览聚合：三个互不依赖的下游并行取数。
 * <p>
 * 写法要点：
 * <ol>
 *   <li>并行靠 {@code @Async} 返回的 future，<b>不是</b> {@code while (!done) Thread.sleep(1000)}
 *       —— 轮询既白等一个轮询间隔，又把线程钉死；</li>
 *   <li>聚合用 {@code allOf(...).join()}，一次性等齐；</li>
 *   <li>单个下游慢不该拖垮整个接口：用 {@code orTimeout} 给物流加超时并降级，
 *       其余两个是核心数据，失败就让它失败（宁可报错也不要展示错的金额）。</li>
 * </ol>
 */
@Service
public class OrderOverviewService {

    private static final Logger log = LoggerFactory.getLogger(OrderOverviewService.class);

    private final DownstreamGateway gateway;
    private final AsyncProperties properties;

    public OrderOverviewService(DownstreamGateway gateway, AsyncProperties properties) {
        this.gateway = gateway;
        this.properties = properties;
    }

    public OrderOverview load(String orderNo, String skuId) {
        long startNanos = System.nanoTime();
        // 先在请求线程取好：orTimeout 触发降级时执行的是调度线程，那里没有租户上下文
        String tenant = TenantContext.get();

        CompletableFuture<CustomerInfo> customerFuture = gateway.customer(orderNo);
        CompletableFuture<StockLevel> stockFuture = gateway.stock(skuId);

        long timeoutMillis = properties.downstream().shippingTimeout().toMillis();
        CompletableFuture<ShippingStatus> shippingFuture = gateway.shipping(orderNo)
                .orTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
                // 只降级物流：超时不代表订单有问题，页面照常展示，标记成"暂不可用"即可
                .exceptionally(ex -> {
                    log.warn("物流查询降级 orderNo={} 原因={}", orderNo, rootCause(ex).toString());
                    return ShippingStatus.unavailable(orderNo, tenant);
                });

        CompletableFuture.allOf(customerFuture, stockFuture, shippingFuture).join();

        long costMillis = (System.nanoTime() - startNanos) / 1_000_000;
        return new OrderOverview(
                orderNo,
                customerFuture.join(),
                stockFuture.join(),
                shippingFuture.join(),
                costMillis);
    }

    /**
     * 剥掉 {@code allOf/exceptionally} 这层 {@link CompletionException} 包装，日志里只留真正的原因。
     *
     * <p>包级可见是为了单测能直接打这几条边界（裸异常、包装但 cause 为 null），
     * 不必为了覆盖一个 unwrap 去伪造一个异步失败。
     */
    static Throwable rootCause(Throwable ex) {
        return ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
    }
}