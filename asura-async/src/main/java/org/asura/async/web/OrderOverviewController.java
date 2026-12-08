package org.asura.async.web;

import org.asura.async.domain.OrderOverview;
import org.asura.async.service.AuditService;
import org.asura.async.service.OrderOverviewService;
import org.asura.async.support.TenantContext;
import org.asura.async.web.dto.AuditAcceptedView;
import org.asura.async.web.dto.AuditRequest;
import org.asura.async.web.dto.OrderOverviewView;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 异步示例入口。租户从请求头来，写进 {@link TenantContext}，由线程池的 TaskDecorator 带进工作线程。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderOverviewController {

    private static final String TENANT_HEADER = "X-Tenant-Id";

    private final OrderOverviewService overviewService;
    private final AuditService auditService;

    public OrderOverviewController(OrderOverviewService overviewService, AuditService auditService) {
        this.overviewService = overviewService;
        this.auditService = auditService;
    }

    @GetMapping("/{orderNo}/overview")
    public OrderOverviewView overview(@PathVariable String orderNo,
                                      @RequestParam(defaultValue = "SKU-1") String skuId,
                                      @RequestHeader(name = TENANT_HEADER, defaultValue = "public") String tenantId) {
        TenantContext.set(tenantId);
        try {
            OrderOverview overview = overviewService.load(orderNo, skuId);
            return OrderOverviewView.from(overview);
        } finally {
            // 请求线程马上会被复用，不清理就会把租户串给下一个请求
            TenantContext.clear();
        }
    }

    /**
     * 异步审计：立刻返回 202，真正的落库在后台线程。
     * <p>
     * 请求体里的校验交给 {@code @Valid}，格式错误在前台就拦住，不会变成一个
     * "接口返回 202、实际后台静默失败"的幽灵问题。
     */
    @PostMapping("/{orderNo}/audit")
    public ResponseEntity<AuditAcceptedView> audit(@PathVariable String orderNo,
                                                   @RequestBody @Valid AuditRequest request,
                                                   @RequestHeader(name = TENANT_HEADER, defaultValue = "public") String tenantId) {
        TenantContext.set(tenantId);
        try {
            auditService.recordAccess(orderNo, request.reason(), request.operator());
            return ResponseEntity.accepted().body(new AuditAcceptedView(orderNo, Instant.now()));
        } finally {
            TenantContext.clear();
        }
    }
}
