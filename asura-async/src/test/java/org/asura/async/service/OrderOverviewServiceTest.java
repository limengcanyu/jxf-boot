package org.asura.async.service;

import org.asura.async.config.AsyncProperties;
import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.OrderOverview;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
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
                new AsyncProperties.Downstream(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1))));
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
        assertThat(overview.costMillis()).isNotNegative();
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
                .isInstanceOf(java.util.concurrent.CompletionException.class)
                .hasMessageContaining("客户服务不可用");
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
