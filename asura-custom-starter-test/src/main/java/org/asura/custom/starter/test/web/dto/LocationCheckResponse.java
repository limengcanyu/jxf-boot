package org.asura.custom.starter.test.web.dto;

/** 同源校验结果，用于在不看日志的情况下确认 check-location 的行为。 */
public record LocationCheckResponse(String host, boolean allowed) {
}
