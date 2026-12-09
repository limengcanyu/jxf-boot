package org.asura.shardingsphere.service.dto;

/**
 * 新增地址入参。
 */
public record CreateAddressCommand(Long userId, String detail) {
}
