package org.asura.hutool.controller;

import org.asura.hutool.domain.OrderSummary;
import org.asura.hutool.dto.CryptoResponse;
import org.asura.hutool.dto.DaysResponse;
import org.asura.hutool.dto.MaskResponse;
import org.asura.hutool.dto.OrderNoResponse;
import org.asura.hutool.dto.ValidateResponse;
import org.asura.hutool.service.HutoolDemoService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 每个接口对应 service 的一个能力，返回具体的响应类型而不是 {@code Map}：
 * 字段名、类型写在 record 里，改的时候编译器会提醒，读接口的人也不用去 service 里猜键名。
 */
@RestController
@RequestMapping("/api/hutool")
public class HutoolDemoController {

    private final HutoolDemoService service;

    public HutoolDemoController(HutoolDemoService service) {
        this.service = service;
    }

    /** 发号 */
    @GetMapping("/order-no")
    public OrderNoResponse orderNo() {
        return new OrderNoResponse(service.nextOrderNo());
    }

    /** 手机号脱敏，入参必须是合法手机号，否则 400 */
    @GetMapping("/mask")
    public MaskResponse mask(@RequestParam String mobile) {
        return new MaskResponse(service.maskMobile(mobile));
    }

    /** 身份证脱敏，只校验位数与字符形状 */
    @GetMapping("/mask/id-card")
    public MaskResponse maskIdCard(@RequestParam String idCard) {
        return new MaskResponse(service.maskIdCard(idCard));
    }

    /** 格式校验，type 只认 mobile / email / citizen-id */
    @GetMapping("/validate")
    public ValidateResponse validate(@RequestParam String value,
                                     @RequestParam(defaultValue = "mobile") String type) {
        return new ValidateResponse(type, service.validate(value, type));
    }

    /** 加密一个值再解回来，确认密钥可用 */
    @GetMapping("/crypto")
    public CryptoResponse crypto(@RequestParam String text) {
        String cipher = service.encrypt(text);
        return new CryptoResponse(cipher, service.decrypt(cipher));
    }

    /** 脱敏后的对象，由 Spring 默认序列化器输出 */
    @GetMapping("/summary")
    public OrderSummary summary(@RequestParam String orderNo, @RequestParam String mobile) {
        return service.buildSummary(orderNo, mobile);
    }

    /**
     * 同一个对象由 Hutool 的 JSONUtil 输出，纯文本。
     *
     * <p>返回 {@code text/plain} 而不是包一层 {@code {"json": "..."}}：把 JSON 串塞进 JSON 字段里
     * 会让客户端收到双重编码的字符串，还得自己再 parse 一次。
     */
    @GetMapping(value = "/summary/json", produces = MediaType.TEXT_PLAIN_VALUE)
    public String summaryJson(@RequestParam String orderNo, @RequestParam String mobile) {
        return service.summaryJson(orderNo, mobile);
    }

    /** 日期差，入参 yyyy-MM-dd */
    @GetMapping("/days")
    public DaysResponse days(@RequestParam String start, @RequestParam String end) {
        return new DaysResponse(service.daysBetween(start, end));
    }
}
