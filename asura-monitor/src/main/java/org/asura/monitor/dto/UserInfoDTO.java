package org.asura.monitor.dto;

/**
 * 用户信息。这里没有密码字段——示例接口不该返回密码。
 *
 * @param recordId 记录 ID
 * @param username 用户名
 */
public record UserInfoDTO(Long recordId, String username) {
}
