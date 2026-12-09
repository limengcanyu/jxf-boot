package org.asura.shardingsphere.web.dto;

import org.asura.shardingsphere.domain.Address;

/**
 * 地址响应体。
 */
public record AddressResponse(Long id, Long userId, String detail) {

    public static AddressResponse from(Address address) {
        return new AddressResponse(address.id(), address.userId(), address.detail());
    }
}
