package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.service.AuditLogService;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.asura.mybatis.plus.web.dto.AuditLogResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 审计日志查询：拦截器写、这里读，方便验证"每次写用户表都留了痕"。 */
@RestController
@RequestMapping("/api/audit-logs")
public class AuditLogController {

    private final AuditLogService auditLogService;

    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public PageResult<AuditLogResponse> search(@RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        return auditLogService.search(page, size).map(AuditLogResponse::from);
    }
}
