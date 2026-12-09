package org.asura.mybatis.plus.infrastructure.persistence.converter;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;

public final class UserConverter {

    private UserConverter() {
    }

    public static User toDomain(UserEntity entity) {
        return User.reconstruct(entity.getId(), entity.getUsername(), entity.getAge(), entity.getEmail(),
                UserStatus.valueOf(entity.getStatus()), entity.getVersion(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public static UserEntity toNewEntity(User user) {
        UserEntity entity = new UserEntity();
        copy(user, entity);
        entity.setVersion(0L);
        entity.setDeleted(0);
        return entity;
    }

    public static void copy(User user, UserEntity entity) {
        entity.setUsername(user.username());
        entity.setAge(user.age());
        entity.setEmail(user.email());
        entity.setStatus(user.status().name());
    }
}
