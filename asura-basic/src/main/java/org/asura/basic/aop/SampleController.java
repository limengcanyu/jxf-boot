package org.asura.basic.aop;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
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
    public ApiResult<String> compute(
            @RequestParam @NotBlank(message = "租户不能为空") String tenantId,
            @RequestParam @NotBlank(message = "公司不能为空") String companyId,
            @RequestParam @NotBlank(message = "薪资月份不能为空")
            @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "薪资月份格式应为 yyyy-MM") String salaryMonth) {
        return ApiResult.ok(sampleService.compute());
    }

    /**
     * 异常链路的入口：service 抛异常 → Controller 与 Service 两组 AfterThrowing 都会打。
     * <p>
     * 三个参数不是装饰：{@link ControllerMethodAspect} 的切点带 {@code args(tenantId, companyId, salaryMonth)}，
     * 签名对不上就不会被增强 —— 之前这里的 {@code computeError()} 没有参数，
     * 于是"方法级切面也能看到异常"这件事从未真正演示过。
     */
    @GetMapping("/compute/error")
    public ApiResult<String> computeError(
            @RequestParam @NotBlank(message = "租户不能为空") String tenantId,
            @RequestParam @NotBlank(message = "公司不能为空") String companyId,
            @RequestParam @NotBlank(message = "薪资月份不能为空")
            @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "薪资月份格式应为 yyyy-MM") String salaryMonth) {
        return ApiResult.ok(sampleService.computeAndFail());
    }
}
