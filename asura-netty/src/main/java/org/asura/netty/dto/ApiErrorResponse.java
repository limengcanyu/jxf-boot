package org.asura.netty.dto;

/**
 * 失败响应，与成功响应一样是"一套形状"。
 *
 * <p>以前失败路径回的是 Spring 默认体 {@code {timestamp,status,error,path}}：{@code error} 是英文原因短语，
 * 控制器里写的"发送失败：Connection refused"这类说明一个字都到不了调用方。
 * 现在成功回 {@link SendResult}、失败回本类型，前端按 {@code error} 判类型就够。
 *
 * @param error   机器可读的错误码，例如 {@code bad-gateway}
 * @param message 给人看的说明
 */
public record ApiErrorResponse(String error, String message) {
}
