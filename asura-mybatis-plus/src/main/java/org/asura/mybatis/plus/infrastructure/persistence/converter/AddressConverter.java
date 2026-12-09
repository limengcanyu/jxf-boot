package org.asura.mybatis.plus.infrastructure.persistence.converter;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AddressEntity;

public final class AddressConverter {

    private AddressConverter() {
    }

    public static Address toDomain(AddressEntity entity) {
        return Address.reconstruct(entity.getId(), entity.getUserId(), entity.getReceiver(), entity.getPhone(),
                entity.getDetail(), entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public static AddressEntity toEntity(Address address) {
        AddressEntity entity = new AddressEntity();
        entity.setId(address.id());
        entity.setUserId(address.userId());
        entity.setReceiver(address.receiver());
        entity.setPhone(address.phone());
        entity.setDetail(address.detail());
        return entity;
    }
}
