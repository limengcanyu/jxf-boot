package org.asura.mybatisplus.druid.dynamic.datasource.service.dto;

import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;

public record TenantSummary(String key, boolean primary, boolean builtin, long userCount,
                            TenantRegistry.PoolSnapshot pool) {
}
