package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.infrastructure.persistence.entity.AddressEntity;

/**
 * 地址互转。
 */
public final class AddressConverter {

    private AddressConverter() {
    }

    public static Address toDomain(AddressEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Address(entity.getAddressId(), entity.getUserId(), entity.getDetail());
    }

    public static AddressEntity toEntity(Address address) {
        AddressEntity entity = new AddressEntity();
        entity.setAddressId(address.id());
        entity.setUserId(address.userId());
        entity.setDetail(address.detail());
        return entity;
    }
}
