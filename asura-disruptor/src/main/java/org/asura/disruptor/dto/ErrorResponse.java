package org.asura.disruptor.dto;

/** 错误响应体，只带一个稳定的错误码和一句人话。 */
public record ErrorResponse(String error, String message) {
}