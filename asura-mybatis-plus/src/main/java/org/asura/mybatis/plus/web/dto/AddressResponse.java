package org.asura.mybatis.plus.web.dto;

import org.asura.mybatis.plus.domain.Address;

public record AddressResponse(Long id, Long userId, String receiver, String phone, String detail) {

    public static AddressResponse from(Address address) {
        return new AddressResponse(address.id(), address.userId(), address.receiver(),
                address.phone(), address.detail());
    }
}
