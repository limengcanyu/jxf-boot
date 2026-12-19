package org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.converter;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.entity.TenantUserEntity;
import org.springframework.stereotype.Component;

@Component
public class TenantUserConverter {

    public TenantUser toDomain(TenantUserEntity entity) {
        return new TenantUser(entity.getId(), entity.getUsername(), entity.getDisplayName(),
                entity.getTenantTag(), entity.getCreatedAt());
    }

    public TenantUserEntity toEntity(TenantUser user) {
        TenantUserEntity entity = new TenantUserEntity();
        entity.setId(user.id());
        entity.setUsername(user.username());
        entity.setDisplayName(user.displayName());
        entity.setTenantTag(user.tenantTag());
        entity.setCreatedAt(user.createdAt());
        return entity;
    }
}
