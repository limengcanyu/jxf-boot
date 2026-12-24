package org.asura.async.web;

import org.asura.async.domain.CustomerInfo;
import org.asura.async.domain.OrderOverview;
import org.asura.async.domain.ShippingStatus;
import org.asura.async.domain.StockLevel;
import org.asura.async.service.AuditService;
import org.asura.async.service.OrderOverviewService;
import org.asura.async.tenant.TenantContext;
import org.asura.async.web.exception.ApiExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 控制器：状态码、租户头绑定、以及 finally 里的上下文清理。
 *
 * <p>清理这一条最容易被当成"多余的防御"删掉——删了以后单测照样绿，
 * 只有并发压测时才会看到 A 的请求读到 B 的租户。这里用"调用完 TenantContext 必须为 null"钉住。
 */
class OrderOverviewControllerTest {

    private OrderOverviewService overviewService;

    private AuditService auditService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        overviewService = mock(OrderOverviewService.class);
        auditService = mock(AuditService.class);
        mvc = MockMvcBuilders.standaloneSetup(new OrderOverviewController(overviewService, auditService))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private static OrderOverview overview(String shippingStatus, boolean degraded) {
        return new OrderOverview("O-1",
                new CustomerInfo("C-O-1", "张三", "tenant-a", "w-1"),
                new StockLevel("SKU-1", 42, "tenant-a", "w-2"),
                new ShippingStatus("O-1", shippingStatus, degraded, "tenant-a", "w-3"), 12);
    }

    @Test
    @DisplayName("概览接口按视图字段返回，租户头透传到 domain 层")
    void overviewMapsToView() throws Exception {
        when(overviewService.load("O-1", "SKU-1")).thenReturn(overview("运输中", false));

        mvc.perform(get("/api/orders/O-1/overview")
                        .header("X-Tenant-Id", "tenant-a")
                        .param("skuId", "SKU-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNo").value("O-1"))
                .andExpect(jsonPath("$.customer.customerId").value("C-O-1"))
                .andExpect(jsonPath("$.stock.available").value(42))
                .andExpect(jsonPath("$.shipping.degraded").value(false))
                .andExpect(jsonPath("$.costMillis").value(12));
    }

    @Test
    @DisplayName("请求处理完必须清掉租户，否则线程复用会串租户")
    void tenantIsClearedAfterRequest() throws Exception {
        when(overviewService.load(anyString(), anyString())).thenAnswer(invocation -> {
            // 处理期间应当能读到请求头里的租户
            assertThat(TenantContext.get()).isEqualTo("tenant-a");
            return overview("运输中", false);
        });

        mvc.perform(get("/api/orders/O-1/overview").header("X-Tenant-Id", "tenant-a"))
                .andExpect(status().isOk());

        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("不带租户头时用 public，不因缺头直接 400")
    void defaultTenantIsPublic() throws Exception {
        when(overviewService.load(anyString(), anyString())).thenAnswer(invocation -> {
            assertThat(TenantContext.get()).isEqualTo("public");
            return overview("运输中", false);
        });

        mvc.perform(get("/api/orders/O-1/overview")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("s kuId 缺省时用 SKU-1")
    void defaultSkuId() throws Exception {
        when(overviewService.load("O-1", "SKU-1")).thenReturn(overview("运输中", false));

        mvc.perform(get("/api/orders/O-1/overview")).andExpect(status().isOk());

        verify(overviewService).load("O-1", "SKU-1");
    }

    @Test
    @DisplayName("审计接口返回 202，因为任务还没执行完")
    void auditReturns202() throws Exception {
        // 异步任务在别的线程跑，租户必须在提交前放进上下文；这里在工作线程还没起来之前抓现场
        java.util.concurrent.atomic.AtomicReference<String> tenantSeenByTask =
                new java.util.concurrent.atomic.AtomicReference<>();
        doAnswer(invocation -> {
            tenantSeenByTask.set(TenantContext.get());
            return null;
        }).when(auditService).recordAccess(anyString(), anyString(), anyString());

        mvc.perform(post("/api/orders/O-1/audit")
                        .header("X-Tenant-Id", "tenant-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"客户要求改地址","operator":"rock"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderNo").value("O-1"))
                .andExpect(jsonPath("$.acceptedAt").exists());

        verify(auditService).recordAccess(eq("O-1"), eq("客户要求改地址"), eq("rock"));
        assertThat(tenantSeenByTask.get())
                .as("删掉 TenantContext.set 之后后台任务读到的是上一轮残留或 null，审计日志串租户")
                .isEqualTo("tenant-a");
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("审计原因为空返回 400，并且不会把空原因丢给后台任务")
    void blankReasonIsRejectedBeforeAsyncCall() throws Exception {
        mvc.perform(post("/api/orders/O-1/audit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"  ","operator":"rock"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.errors[0]").value("reason: 审计原因不能为空"));

        verify(auditService, never()).recordAccess(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("请求体不是合法 JSON 时返回 400 + 可读 title，而不是 500 堆栈")
    void malformedJsonIsBadRequest() throws Exception {
        mvc.perform(post("/api/orders/O-1/audit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"))
                .andExpect(jsonPath("$.detail").value("请求体无法解析，请检查 JSON 格式与字段类型"));

        verify(auditService, never()).recordAccess(anyString(), anyString(), anyString());
    }
}
