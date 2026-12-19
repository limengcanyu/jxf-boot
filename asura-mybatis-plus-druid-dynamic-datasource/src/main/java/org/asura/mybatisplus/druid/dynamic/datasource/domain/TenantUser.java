package org.asura.mybatisplus.druid.dynamic.datasource.domain;

import java.time.Instant;

/**
 * 租户用户。{@code tenantTag} 记录这条数据属于哪个库，用来在接口和测试里证明"确实切过去了"。
 */
public record TenantUser(Long id, String username, String displayName, String tenantTag, Instant createdAt) {

    public static TenantUser create(String username, String displayName, String tenantTag) {
        return new TenantUser(null, username, displayName, tenantTag, Instant.now());
    }
}
