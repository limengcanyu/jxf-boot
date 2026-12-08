package org.asura.async;

import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.OrderOverview;
import org.asura.async.service.AuditService;
import org.asura.async.service.DownstreamGateway;
import org.asura.async.service.OrderOverviewService;
import org.asura.async.support.AsyncFailureRecorder;
import org.asura.async.support.TenantContext;
import org.asura.test.Wait;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异步行为测试：断言"跑在哪个线程、租户有没有传过去、并行有没有真的并行、异常有没有被兜住"。
 * 不断言实现细节（哪个池、队列多大），只断言可观测结果。
 */
@SpringBootTest(properties = {
        // 拉大延迟让"并行 vs 串行"的差距明确到不会被机器抖动吃掉
        "async.downstream.customer-delay=200ms",
        "async.downstream.stock-delay=200ms",
        "async.downstream.shipping-delay=200ms",
        "async.downstream.shipping-timeout=5s"
})
class AsyncBehaviorIT {

    @Autowired
    private DownstreamGateway gateway;

    @Autowired
    private OrderOverviewService overviewService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private AsyncFailureRecorder failureRecorder;

    @BeforeEach
    void setUp() {
        failureRecorder.clear();
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("租户上下文进了工作线程，且线程名来自自定义线程池")
    void tenantReachesWorkerThread() {
        TenantContext.set("tenant-42");

        CustomerInfo info = gateway.customer("SO-1").join();

        assertThat(info.tenantSeen()).isEqualTo("tenant-42");
        assertThat(info.workerThread())
                .as("必须跑在自定义池上，而不是默认执行器")
                .startsWith("asura-async-");
    }

    @Test
    @DisplayName("三个下游并行：总耗时接近最慢的那个，而不是三者相加")
    void downstreamRunsInParallel() {
        OrderOverview overview = overviewService.load("SO-2", "SKU-1");

        assertThat(overview.customer().customerId()).isEqualTo("C-SO-2");
        assertThat(overview.stock().available()).isEqualTo(42);
        assertThat(overview.shipping().degraded()).isFalse();
        assertThat(overview.costMillis())
                .as("串行需要 600ms，并行应该明显更短")
                .isLessThan(500);
    }

    @Test
    @DisplayName("void 异步方法的异常被 AsyncUncaughtExceptionHandler 接住，而不是静默消失")
    void voidAsyncFailureIsRecorded() {
        auditService.recordAccess("SO-3FAIL", "回归测试", "tester");

        Wait.until(() -> !failureRecorder.snapshot().isEmpty(),
                Duration.ofSeconds(3), "等待异步异常被记录");
        assertThat(failureRecorder.snapshot().getFirst())
                .contains("recordAccess")
                .contains("审计落库失败");
    }
}