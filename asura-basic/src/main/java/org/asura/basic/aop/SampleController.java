package org.asura.basic.aop;

import org.asura.basic.dto.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AOP 演示的入口。
 *
 * <p>整改前 {@code compute} 的真实实现只有一句 {@code throw new Exception()}，
 * 调用 service 的那行被注释掉了——所以 {@link ServiceLayerAspect} 和 {@link ServiceMethodAspect}
 * 永远不触发，整个"Service 层切面"的演示是死的；同时因为抛异常，接口固定 500。
 *
 * <p>现在两个方法都真的调到 service：{@code /aop/compute} 走正常链路，
 * {@code /aop/compute/error} 走异常链路。
 */
@RestController
@RequestMapping("/aop")
public class SampleController {

    private final SampleService sampleService;

    public SampleController(SampleService sampleService) {
        this.sampleService = sampleService;
    }

    /** curl "http://localhost:8174/aop/compute?tenantId=tenant_001&companyId=company_001&salaryMonth=2020-01" */
    @GetMapping("/compute")
    public ApiResult<String> compute(@RequestParam String tenantId,
                                     @RequestParam String companyId,
                                     @RequestParam String salaryMonth) {
        return ApiResult.ok(sampleService.compute());
    }

    /** 异常链路的入口：service 抛异常 → Controller 与 Service 两组 AfterThrowing 都会打 */
    @GetMapping("/compute/error")
    public ApiResult<String> computeError() {
        return ApiResult.ok(sampleService.computeAndFail());
    }
}
