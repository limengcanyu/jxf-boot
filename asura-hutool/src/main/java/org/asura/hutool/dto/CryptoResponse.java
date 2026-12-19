package org.asura.hutool.dto;

/** 加密并回解，用于直观确认"同一把密钥能解回来" */
public record CryptoResponse(String cipher, String plain) {
}
