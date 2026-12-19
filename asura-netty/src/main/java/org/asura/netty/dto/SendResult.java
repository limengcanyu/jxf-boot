package org.asura.netty.dto;

/**
 * 一次发送的结果，包含服务端真正回了什么。
 *
 * @param mode  {@code temporary}（每次新建连接）或 {@code persistent}（复用长连接）
 * @param name  发出的名字
 * @param reply 服务端回包原文
 */
public record SendResult(String mode, String name, String reply) {
}