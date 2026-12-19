package org.asura.completablefuture.dto;

/**
 * 聚合接口失败时的响应体。
 *
 * @param code    机器可识别的错误码，调用方按它做降级判断
 * @param message 给人看的说明，保留下游的原始错误信息
 */
public record AsyncErrorResponse(String code, String message) {
}
