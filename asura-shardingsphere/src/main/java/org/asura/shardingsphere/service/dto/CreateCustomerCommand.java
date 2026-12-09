package org.asura.shardingsphere.service.dto;

/**
 * 注册客户入参。手机号在加密规格下以密文落库。
 */
public record CreateCustomerCommand(String name, String mobile) {
}
