package org.asura.mybatisplus.druid.dynamic.datasource.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TenantUserTest {

    @Test
    void createHasNoIdAndKeepsTenantTag() {
        TenantUser user = TenantUser.create("alice", "爱丽丝", "tenant_a");

        assertThat(user.id()).isNull();
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.tenantTag()).isEqualTo("tenant_a");
        assertThat(user.createdAt()).isNotNull();
    }
}
