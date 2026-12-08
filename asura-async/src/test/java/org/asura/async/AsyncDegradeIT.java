package org.asura.async;

import org.asura.async.domain.OrderOverview;
import org.asura.async.service.OrderOverviewService;
import org.asura.async.support.TenantContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 超时降级：物流变慢时页面不该被拖死。
 * <p>
 * 用独立的属性配置（物流 500ms、超时 100ms）把"慢"造出来，不靠 sleep 赌时间。
 */
@SpringBootTest(properties = {
        "async.downstream.customer-delay=20ms",
        "async.downstream.stock-delay=20ms",
        "async.downstream.shipping-delay=500ms",
        "async.downstream.shipping-timeout=100ms"
})
class AsyncDegradeIT {

    @Autowired
    private OrderOverviewService overviewService;

    @Test
    @DisplayName("物流超时只降级物流字段，核心数据照常返回，整体耗时不被慢下游拖住")
    void shippingTimeoutDegradesOnlyShipping() {
        TenantContext.set("tenant-degrade");
        OrderOverview overview;
        try {
            overview = overviewService.load("SO-9", "SKU-1");
        } finally {
            TenantContext.clear();
        }

        assertThat(overview.customer().customerId()).isEqualTo("C-SO-9");
        assertThat(overview.stock().available()).isEqualTo(42);
        assertThat(overview.shipping().degraded()).isTrue();
        assertThat(overview.shipping().status()).isEqualTo("暂不可用");
        // 降级体跑在超时调度线程上，租户得靠请求线程预先捕获
        assertThat(overview.shipping().tenantSeen()).isEqualTo("tenant-degrade");
        assertThat(overview.costMillis())
                .as("超时 100ms，绝不该等满 500ms 的物流")
                .isLessThan(450);
    }
}