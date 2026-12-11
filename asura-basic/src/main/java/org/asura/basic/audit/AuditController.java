package org.asura.basic.audit;

import org.asura.basic.dto.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计演示的入口。
 *
 * <p>整改前 {@code org.asura.annotation} 包里只有 service + 切面，没有任何 controller：
 * 起了服务也没有一个能点的 URL，只能靠单元测试里的 `System.out.println` 间接验证。
 */
@RestController
@RequestMapping("/audit")
public class AuditController {

    private final AuditTargetService auditTargetService;

    public AuditController(AuditTargetService auditTargetService) {
        this.auditTargetService = auditTargetService;
    }

    @GetMapping("/add")
    public ApiResult<String> add() {
        return ApiResult.ok(auditTargetService.addRecord());
    }

    @GetMapping("/update")
    public ApiResult<String> update() {
        return ApiResult.ok(auditTargetService.updateRecord());
    }

    /** 睡 1200 毫秒，日志里会出现"耗时超过 1000 毫秒"的 warn */
    @GetMapping("/slow")
    public ApiResult<String> slow() {
        return ApiResult.ok(auditTargetService.slowRecord());
    }
}
