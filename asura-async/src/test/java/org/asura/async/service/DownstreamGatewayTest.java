package org.asura.async.service;

import org.asura.async.config.AsyncProperties;
import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
import org.asura.async.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 下游模拟器。
 *
 * <p>延迟全部设 0：这里要验的是"返回了什么、租户读到了没有"，不是"等了多久"。
 * 中断分支单独测——它决定了线程被打断时是静默返回还是抛错。
 */
class DownstreamGatewayTest {

    private final DownstreamGateway gateway = new DownstreamGateway(new AsyncProperties(
            new AsyncProperties.Pool(1, 1, 1, "test-", Duration.ofSeconds(1)),
            new AsyncProperties.Downstream(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1),
                    Duration.ofSeconds(8))));

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        Thread.interrupted();
    }

    @Test
    @DisplayName("下游延迟配了就会真等：睡眠被删掉时三个下游全是 0ms，「并行聚合」这条演示就失去意义")
    void configuredDelayIsActuallySlept() {
        DownstreamGateway slow = new DownstreamGateway(new AsyncProperties(
                new AsyncProperties.Pool(1, 1, 1, "test-", Duration.ofSeconds(1)),
                new AsyncProperties.Downstream(Duration.ZERO, Duration.ofMillis(150), Duration.ofMillis(150),
                        Duration.ofSeconds(1), Duration.ofSeconds(8))));

        long begin = System.nanoTime();
        slow.stock("SKU-1").join();
        slow.shipping("O-1").join();
        long elapsedMillis = (System.nanoTime() - begin) / 1_000_000;

        assertThat(elapsedMillis)
                .as("两个 150ms 的下游串行等，至少 250ms；只断下界，避免 CI 调度抖动")
                .isGreaterThanOrEqualTo(250);
    }

    @Test
    @DisplayName("客户信息带上订单号与当前租户，线程名不为空（能证明异步真的跑了）")
    void customerCarriesTenantAndThread() {
        TenantContext.set("tenant-a");

        CustomerInfo info = gateway.customer("O-1").join();

        assertThat(info.customerId()).isEqualTo("C-O-1");
        assertThat(info.name()).isEqualTo("张三");
        assertThat(info.tenantSeen()).isEqualTo("tenant-a");
        assertThat(info.workerThread()).isNotBlank();
    }

    @Test
    @DisplayName("库存返回 sku、数量与租户")
    void stockCarriesTenant() {
        TenantContext.set("tenant-b");

        StockLevel level = gateway.stock("SKU-9").join();

        assertThat(level.skuId()).isEqualTo("SKU-9");
        assertThat(level.available()).isEqualTo(42);
        assertThat(level.tenantSeen()).isEqualTo("tenant-b");
    }

    @Test
    @DisplayName("物流默认不是降级态")
    void shippingIsNotDegraded() {
        TenantContext.set("tenant-c");

        ShippingStatus status = gateway.shipping("O-2").join();

        assertThat(status.orderNo()).isEqualTo("O-2");
        assertThat(status.status()).isEqualTo("运输中");
        assertThat(status.degraded()).isFalse();
        assertThat(status.tenantSeen()).isEqualTo("tenant-c");
    }

    @Test
    @DisplayName("key 以 FAIL 结尾时下游抛错，给 502 那条路留一个可复现的入口")
    void failSuffixTriggersDownstreamError() {
        assertThatThrownBy(() -> gateway.customer("SO-FAIL"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("客户服务不可用");
        assertThatThrownBy(() -> gateway.stock("SKU-FAIL"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("库存服务不可用");
        assertThat(gateway.customer("SO-OK")).isNotNull();
        assertThat(gateway.customer(null)).as("null key 不能 NPE").isNotNull();
    }

    @Test
    @DisplayName("线程被中断时抛 IllegalStateException 并保留中断标记，不能静默返回一份假数据")
    void interruptedSleepThrowsAndKeepsFlag() {
        DownstreamGateway slow = new DownstreamGateway(new AsyncProperties(
                new AsyncProperties.Pool(1, 1, 1, "test-", Duration.ofSeconds(1)),
                new AsyncProperties.Downstream(Duration.ofSeconds(5), Duration.ZERO, Duration.ZERO,
                        Duration.ofSeconds(1), Duration.ofSeconds(8))));
        Thread.currentThread().interrupt();

        assertThatThrownBy(() -> slow.customer("O-3"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("中断");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }
}
