package org.asura.mybatisplus.druid.dynamic.datasource.web;

import java.time.Instant;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.CreateUserCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.TenantResponse;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.UserResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DTO 是接口契约：字段漏一个，前端就拿不到。
 */
class WebDtosTest {

    @Test
    @DisplayName("TenantResponse 把池快照摊平成嵌套对象")
    void tenantResponseFlattensPoolSnapshot() {
        TenantSummary summary = new TenantSummary("tenant_a", false, false, 3,
                new TenantRegistry.PoolSnapshot(1, 2, 8, 0, 5));

        TenantResponse response = TenantResponse.from(summary);

        assertThat(response.key()).isEqualTo("tenant_a");
        assertThat(response.userCount()).isEqualTo(3);
        assertThat(response.pool().active()).isEqualTo(1);
        assertThat(response.pool().idle()).isEqualTo(2);
        assertThat(response.pool().max()).isEqualTo(8);
        assertThat(response.pool().created()).isEqualTo(5);
    }

    @Test
    @DisplayName("UserResponse 字段与领域对象一致")
    void userResponseMapsDomainFields() {
        Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
        UserResponse response = UserResponse.from(new TenantUser(9L, "dave", "戴夫", "tenant_b", createdAt));

        assertThat(response.id()).isEqualTo(9L);
        assertThat(response.username()).isEqualTo("dave");
        assertThat(response.displayName()).isEqualTo("戴夫");
        assertThat(response.tenantTag()).isEqualTo("tenant_b");
        assertThat(response.createdAt()).isEqualTo(createdAt);
    }

    @Test
    @DisplayName("命令对象只带业务字段")
    void commandsCarryOnlyBusinessFields() {
        CreateUserCommand create = new CreateUserCommand("alice", "爱丽丝");
        RegisterTenantCommand register = new RegisterTenantCommand("fresh_co", "新公司");

        assertThat(create.username()).isEqualTo("alice");
        assertThat(create.displayName()).isEqualTo("爱丽丝");
        assertThat(register.key()).isEqualTo("fresh_co");
        assertThat(register.displayName()).isEqualTo("新公司");
    }
}
