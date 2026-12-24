package org.asura.async.service;

import org.asura.async.config.AsyncProperties;
import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.OrderOverview;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
import org.asura.async.exception.AggregationTimeoutException;
import org.asura.async.exception.DownstreamFailureException;
import org.asura.async.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 聚合逻辑。
 *
 * <p>三个下游用 mock 返回已完成的 future——这样测的是"怎么拼"，不是"等多久"。
 * 降级分支必须能单独触发：真超时（等 5 秒）在单测里既慢又不稳定。
 */
class OrderOverviewServiceTest {

    private DownstreamGateway gateway;

    private OrderOverviewService service;

    @BeforeEach
    void setUp() {
        gateway = mock(DownstreamGateway.class);
        service = new OrderOverviewService(gateway, new AsyncProperties(
                new AsyncProperties.Pool(1, 1, 1, "test-", Duration.ofSeconds(1)),
                new AsyncProperties.Downstream(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1),
                        Duration.ofSeconds(8))));
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private void stubAll() {
        when(gateway.customer("O-1")).thenReturn(CompletableFuture.completedFuture(
                new CustomerInfo("C-O-1", "张三", "tenant-a", "w-1")));
        when(gateway.stock("SKU-1")).thenReturn(CompletableFuture.completedFuture(
                new StockLevel("SKU-1", 42, "tenant-a", "w-2")));
        when(gateway.shipping("O-1")).thenReturn(CompletableFuture.completedFuture(
                new ShippingStatus("O-1", "运输中", false, "tenant-a", "w-3")));
    }

    @Test
    @DisplayName("三个下游都正常时原样聚合，costMillis 不为负")
    void aggregatesAllDownstreams() {
        stubAll();

        OrderOverview overview = service.load("O-1", "SKU-1");

        assertThat(overview.orderNo()).isEqualTo("O-1");
        assertThat(overview.customer().customerId()).isEqualTo("C-O-1");
        assertThat(overview.stock().available()).isEqualTo(42);
        assertThat(overview.shipping().status()).isEqualTo("运输中");
        assertThat(overview.costMillis())
                .as("减法改成加法会变成 epoch 天文数字，除法改成乘法同样离谱")
                .isBetween(0L, 2_000L);
    }

    @Test
    @DisplayName("物流失败降级成「暂不可用」，但订单其余部分照常返回")
    void shippingFailureDegradesOnlyShipping() {
        when(gateway.customer("O-1")).thenReturn(CompletableFuture.completedFuture(
                new CustomerInfo("C-O-1", "张三", "tenant-a", "w-1")));
        when(gateway.stock("SKU-1")).thenReturn(CompletableFuture.completedFuture(
                new StockLevel("SKU-1", 42, "tenant-a", "w-2")));
        when(gateway.shipping("O-1")).thenReturn(
                CompletableFuture.failedFuture(new IllegalStateException("物流超时")));

        OrderOverview overview = service.load("O-1", "SKU-1");

        assertThat(overview.shipping().degraded()).isTrue();
        assertThat(overview.shipping().status()).isEqualTo("暂不可用");
        assertThat(overview.customer().name()).isEqualTo("张三");
        assertThat(overview.stock().available()).isEqualTo(42);
    }

    @Test
    @DisplayName("降级体里的租户来自请求线程，不能是超时调度线程上的 null")
    void degradedShippingKeepsCallerTenant() {
        TenantContext.set("tenant-a");
        when(gateway.customer("O-1")).thenReturn(CompletableFuture.completedFuture(
                new CustomerInfo("C-O-1", "张三", "tenant-a", "w-1")));
        when(gateway.stock("SKU-1")).thenReturn(CompletableFuture.completedFuture(
                new StockLevel("SKU-1", 42, "tenant-a", "w-2")));
        when(gateway.shipping("O-1")).thenReturn(
                CompletableFuture.failedFuture(new RuntimeException("boom")));

        OrderOverview overview = service.load("O-1", "SKU-1");

        assertThat(overview.shipping().tenantSeen()).isEqualTo("tenant-a");
    }

    @Test
    @DisplayName("核心数据（客户）失败时不降级：宁可整单报错，也不展示一份缺字段的页面")
    void customerFailurePropagates() {
        when(gateway.customer("O-1")).thenReturn(
                CompletableFuture.failedFuture(new IllegalStateException("客户服务不可用")));
        when(gateway.stock("SKU-1")).thenReturn(CompletableFuture.completedFuture(
                new StockLevel("SKU-1", 42, "tenant-a", "w-2")));
        when(gateway.shipping("O-1")).thenReturn(CompletableFuture.completedFuture(
                new ShippingStatus("O-1", "运输中", false, "tenant-a", "w-3")));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.load("O-1", "SKU-1"))
                .isInstanceOf(DownstreamFailureException.class)
                .hasMessageContaining("O-1")
                // 下游真正抛的异常是 cause：不许多垫一层 ExecutionException，
                // 否则日志里每条都带 "java.util.concurrent.ExecutionException:" 前缀
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("客户服务不可用");
    }

    @Test
    @DisplayName("核心下游失败抛的是 DownstreamFailureException（→502），不是 CompletionException（→500）")
    void coreFailureIsNotReportedAsServerFault() {
        when(gateway.customer("O-2")).thenReturn(CompletableFuture.completedFuture(
                new CustomerInfo("C-O-2", "张三", "tenant-a", "w-1")));
        when(gateway.stock("SKU-2")).thenReturn(
                CompletableFuture.failedFuture(new IllegalStateException("库存服务不可用")));
        when(gateway.shipping("O-2")).thenReturn(CompletableFuture.completedFuture(
                new ShippingStatus("O-2", "运输中", false, "tenant-a", "w-3")));

        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> service.load("O-2", "SKU-2"));

        assertThat(thrown)
                .as("依赖挂了不该表现得像我们代码错了：既不是 CompletionException，也不能是裸的 500 路径")
                .isInstanceOf(DownstreamFailureException.class)
                .isNotInstanceOf(java.util.concurrent.CompletionException.class);
        assertThat(thrown.getCause())
                .as("cause 必须是下游异常本身，而不是包装它的 ExecutionException")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("库存服务不可用");
    }

    @Test
    @DisplayName("总闸到点就失败：下游没回来不再无限等，抛 AggregationTimeoutException")
    void overallTimeoutFailsFast() {
        OrderOverviewService tight = new OrderOverviewService(gateway, new AsyncProperties(
                new AsyncProperties.Pool(1, 1, 1, "test-", Duration.ofSeconds(1)),
                new AsyncProperties.Downstream(Duration.ZERO, Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(1), Duration.ofMillis(50))));
        // 三个都不完成：模拟下游挂住（真实场景是 HTTP 客户端没有超时，或者默认 60 秒）
        when(gateway.customer("O-1")).thenReturn(new CompletableFuture<>());
        when(gateway.stock("SKU-1")).thenReturn(new CompletableFuture<>());
        when(gateway.shipping("O-1")).thenReturn(new CompletableFuture<>());

        long start = System.nanoTime();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tight.load("O-1", "SKU-1"))
                .isInstanceOf(AggregationTimeoutException.class)
                .hasMessageContaining("超时")
                .hasMessageContaining("O-1");

        // 改前这里是 allOf(...).join()，上面三个 future 永远不完成 → 这一行会挂死测试
        long costMillis = (System.nanoTime() - start) / 1_000_000;
        assertThat(costMillis).as("总闸 50ms，实际等 %dms", costMillis).isLessThan(2_000);
    }

    @Test
    @DisplayName("等待过程中被中断：抛 IllegalStateException 并保留中断标记")
    void interruptedAggregationKeepsFlag() {
        when(gateway.customer("O-1")).thenReturn(new CompletableFuture<>());
        when(gateway.stock("SKU-1")).thenReturn(new CompletableFuture<>());
        when(gateway.shipping("O-1")).thenReturn(new CompletableFuture<>());
        Thread.currentThread().interrupt();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.load("O-1", "SKU-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("中断");

        assertThat(Thread.interrupted()).as("中断标记必须保留，否则上层看不到取消信号").isTrue();
    }

    @Test
    @DisplayName("降级日志只留真正原因：CompletionException 要剥掉，裸异常原样返回")
    void rootCauseUnwrapsCompletionExceptionOnly() {
        IllegalStateException raw = new IllegalStateException("物流超时");

        assertThat(OrderOverviewService.rootCause(raw)).isSameAs(raw);
        assertThat(OrderOverviewService.rootCause(new java.util.concurrent.CompletionException(raw))).isSameAs(raw);
        java.util.concurrent.CompletionException nullCause = new java.util.concurrent.CompletionException(
                (Throwable) null);
        assertThat(OrderOverviewService.rootCause(nullCause)).isSameAs(nullCause);
    }
}
