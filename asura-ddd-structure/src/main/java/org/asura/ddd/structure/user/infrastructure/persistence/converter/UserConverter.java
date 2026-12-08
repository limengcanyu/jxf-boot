package org.asura.ddd.structure.user.infrastructure.persistence.converter;

import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.infrastructure.persistence.UserEntity;

/**
 * 领域对象与表记录之间的翻译。
 * <p>
 * 单独成类而不是写在仓储里：同一个实体可能被 INSERT/UPDATE/SELECT 三处用到，
 * 转换逻辑写散了三处必然漂移。
 */
public final class UserConverter {

    private UserConverter() {
    }

    public static User toDomain(UserEntity entity) {
        return User.reconstruct(
                entity.getId(),
                entity.getUsername(),
                entity.getEmail(),
                new PhoneNumber(entity.getPhoneCountryCode(), entity.getPhoneNumber()),
                new Address(entity.getAddressProvince(), entity.getAddressCity(), entity.getAddressDistrict(),
                        entity.getAddressDetail(), entity.getAddressZipCode()),
                Boolean.TRUE.equals(entity.getEnabled()),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    public static UserEntity toNewEntity(User user) {
        UserEntity entity = new UserEntity();
        entity.setId(user.id());
        entity.setVersion(1L);
        copy(user, entity);
        return entity;
    }

    public static void copy(User user, UserEntity entity) {
        entity.setUsername(user.username());
        entity.setEmail(user.email());
        entity.setPhoneCountryCode(user.phoneNumber().countryCode());
        entity.setPhoneNumber(user.phoneNumber().number());
        entity.setAddressProvince(user.address().province());
        entity.setAddressCity(user.address().city());
        entity.setAddressDistrict(user.address().district());
        entity.setAddressDetail(user.address().detail());
        entity.setAddressZipCode(user.address().zipCode());
        entity.setEnabled(user.enabled());
        entity.setCreatedAt(user.createdAt());
        entity.setUpdatedAt(user.updatedAt());
    }
}
