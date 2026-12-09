package org.asura.mybatisplus.druid.dynamic.datasource.web.dto;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;

import java.time.Instant;

public record UserResponse(Long id, String username, String displayName, String tenantTag, Instant createdAt) {

    public static UserResponse from(TenantUser user) {
        return new UserResponse(user.id(), user.username(), user.displayName(), user.tenantTag(), user.createdAt());
    }
}
