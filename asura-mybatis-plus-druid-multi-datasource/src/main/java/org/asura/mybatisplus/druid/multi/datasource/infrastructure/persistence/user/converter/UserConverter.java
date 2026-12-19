package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.converter;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.entity.UserEntity;
import org.springframework.stereotype.Component;

@Component
public class UserConverter {

    public User toDomain(UserEntity entity) {
        return new User(entity.getId(), entity.getUsername(), entity.getDisplayName(),
                entity.getOrderCount() == null ? 0 : entity.getOrderCount(), entity.getCreatedAt());
    }
}
