package org.asura.async.service;

import org.asura.async.config.AsyncExecutorConfig;
import org.asura.async.config.AsyncProperties;
import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
import org.asura.async.tenant.TenantContext;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * 模拟三个下游调用。
 * <p>
 * 单独成类不是为了分层好看：<b>{@code @Async} 靠代理生效，同类内部调用会退化成同步执行</b>。
 * 旧实现里把 {@code task7()} 和它调用的异步方法放在同一个类里，注释还写着"本类中其它异步方法，
 * 不会异步执行"，最后靠 sleep 把问题藏过去了。
 */
@Service
public class DownstreamGateway {

    private final AsyncProperties properties;

    public DownstreamGateway(AsyncProperties properties) {
        this.properties = properties;
    }

    @Async(AsyncExecutorConfig.EXECUTOR_BEAN)
    public CompletableFuture<CustomerInfo> customer(String orderNo) {
        failIfAsked(orderNo, "客户服务不可用");
        sleep(properties.downstream().customerDelay());
        return CompletableFuture.completedFuture(new CustomerInfo(
                "C-" + orderNo, "张三", TenantContext.get(), Thread.currentThread().getName()));
    }

    @Async(AsyncExecutorConfig.EXECUTOR_BEAN)
    public CompletableFuture<StockLevel> stock(String skuId) {
        failIfAsked(skuId, "库存服务不可用");
        sleep(properties.downstream().stockDelay());
        return CompletableFuture.completedFuture(new StockLevel(
                skuId, 42, TenantContext.get(), Thread.currentThread().getName()));
    }

    @Async(AsyncExecutorConfig.EXECUTOR_BEAN)
    public CompletableFuture<ShippingStatus> shipping(String orderNo) {
        sleep(properties.downstream().shippingDelay());
        return CompletableFuture.completedFuture(new ShippingStatus(
                orderNo, "运输中", false, TenantContext.get(), Thread.currentThread().getName()));
    }

    /**
     * 故意失败的开关：key 以 {@code FAIL} 结尾时抛错。
     * <p>
     * 真实下游不会在测试里挂掉，而没有"核心下游失败"这个输入，502 那条路就只能靠单测伪造 future，
     * 端到端根本走不到。这里的判断放在工作线程里（{@code @Async} 方法体内），
     * 和真实失败的表现一致：调用方拿到的是"future 异常完成"，不是"提交时就抛"。
     */
    private void failIfAsked(String key, String message) {
        if (key != null && key.endsWith("FAIL")) {
            throw new IllegalStateException(message + "（模拟）：" + key);
        }
    }

    private void sleep(java.time.Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("下游调用被中断", e);
        }
    }
}