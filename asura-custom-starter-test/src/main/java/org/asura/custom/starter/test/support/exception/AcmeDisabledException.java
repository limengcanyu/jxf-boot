package org.asura.custom.starter.test.support.exception;

import org.springframework.http.HttpStatus;

/** acme.enabled=false 时能力不存在，返回 503 而不是 500：这是"暂时不可用"，不是"代码错了"。 */
public class AcmeDisabledException extends ApiException {

    public AcmeDisabledException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "acme 能力未启用（acme.enabled=false）");
    }
}
