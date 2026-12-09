package org.asura.custom.starter.test.web.dto;

/** 签名结果。带上算法名与原文长度，调用方不必猜签名是对什么算的。 */
public record SignResponse(String algorithm, String signature, int payloadLength) {
}
