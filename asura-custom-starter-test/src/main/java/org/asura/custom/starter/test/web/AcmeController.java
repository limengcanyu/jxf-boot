package org.asura.custom.starter.test.web;

import org.asura.custom.starter.autoconfigure.AcmeProperties;
import org.asura.custom.starter.service.AcmeService;
import org.asura.custom.starter.test.support.exception.AcmeDisabledException;
import org.asura.custom.starter.test.web.dto.AcmeInfoResponse;
import org.asura.custom.starter.test.web.dto.LocationCheckResponse;
import org.asura.custom.starter.test.web.dto.SignRequest;
import org.asura.custom.starter.test.web.dto.SignResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 把 starter 的能力暴露成 HTTP 接口，方便用 curl 观察装配结果。
 *
 * <p>关键点：{@code AcmeService} 用 {@link ObjectProvider} 取而不是直接注入。
 * starter 带 {@code acme.enabled} 开关，关掉后这个 Bean 不存在；
 * 直接 {@code @Autowired} 会让"关掉开关"变成"应用起不来"，开关也就失去意义了。
 */
@RestController
@RequestMapping("/api/acme")
public class AcmeController {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final ObjectProvider<AcmeService> serviceProvider;
    private final AcmeProperties properties;

    public AcmeController(ObjectProvider<AcmeService> serviceProvider, AcmeProperties properties) {
        this.serviceProvider = serviceProvider;
        this.properties = properties;
    }

    @GetMapping("/info")
    public AcmeInfoResponse info() {
        return new AcmeInfoResponse(
                serviceProvider.getIfAvailable() != null,
                properties.baseUrl().toString(),
                properties.checkLocation(),
                properties.loginTimeout().toMillis() + "ms",
                properties.hasApiKey());
    }

    @PostMapping("/sign")
    public SignResponse sign(@RequestBody SignRequest request) {
        if (request == null || request.payload() == null || request.payload().isBlank()) {
            throw new IllegalArgumentException("payload 不能为空");
        }
        String payload = request.payload();
        String signature = requireService().sign(payload);
        return new SignResponse(HMAC_ALGORITHM, signature, payload.length());
    }

    @GetMapping("/location")
    public LocationCheckResponse location(@RequestParam(name = "host", required = false) String host) {
        return new LocationCheckResponse(host, requireService().locationAllowed(host));
    }

    private AcmeService requireService() {
        AcmeService service = serviceProvider.getIfAvailable();
        if (service == null) {
            throw new AcmeDisabledException();
        }
        return service;
    }
}
