package org.asura.mybatisplus.druid.dynamic.datasource.web.dto;

import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;

public record TenantResponse(String key, boolean primary, boolean builtin, long userCount, Pool pool) {

    public static TenantResponse from(TenantSummary summary) {
        return new TenantResponse(summary.key(), summary.primary(), summary.builtin(), summary.userCount(),
                new Pool(summary.pool().active(), summary.pool().idle(), summary.pool().max(),
                        summary.pool().waiting(), summary.pool().created()));
    }

    public record Pool(int active, int idle, int max, int waiting, long created) {
    }
}
