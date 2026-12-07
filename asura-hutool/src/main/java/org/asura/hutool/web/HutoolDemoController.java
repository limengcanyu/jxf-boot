package org.asura.hutool.web;

import org.asura.hutool.service.HutoolDemoService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/hutool")
public class HutoolDemoController {

    private final HutoolDemoService service;

    public HutoolDemoController(HutoolDemoService service) {
        this.service = service;
    }

    @GetMapping("/order-no")
    public Map<String, String> orderNo() {
        return Map.of("orderNo", service.nextOrderNo());
    }

    @GetMapping("/mask")
    public Map<String, String> mask(@RequestParam String mobile) {
        return Map.of("mobile", service.maskMobile(mobile));
    }

    @GetMapping("/validate")
    public Map<String, Object> validate(@RequestParam String value,
                                        @RequestParam(defaultValue = "mobile") String type) {
        boolean valid = "email".equalsIgnoreCase(type) ? service.isEmail(value) : service.isMobile(value);
        return Map.of("type", type, "valid", valid);
    }

    @GetMapping("/crypto")
    public Map<String, String> crypto(@RequestParam String text) {
        String cipher = service.encrypt(text);
        return Map.of("cipher", cipher, "plain", service.decrypt(cipher));
    }

    @GetMapping("/summary")
    public Map<String, String> summary(@RequestParam String orderNo, @RequestParam String mobile) {
        return Map.of("json", service.summaryJson(orderNo, mobile));
    }

    @GetMapping("/days")
    public Map<String, Long> days(@RequestParam String start, @RequestParam String end) {
        return Map.of("days", service.daysBetween(start, end));
    }
}
