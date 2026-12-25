package org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.converter;

import java.time.Instant;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.entity.TenantUserEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TenantUserConverterTest {

    private final TenantUserConverter converter = new TenantUserConverter();

    @Test
    @DisplayName("实体 → 领域：字段一一对应")
    void toDomainCopiesEveryField() {
        TenantUserEntity entity = new TenantUserEntity();
        entity.setId(3L);
        entity.setUsername("alice");
        entity.setDisplayName("爱丽丝");
        entity.setTenantTag("tenant_a");
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));

        TenantUser user = converter.toDomain(entity);

        assertThat(user.id()).isEqualTo(3L);
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.displayName()).isEqualTo("爱丽丝");
        assertThat(user.tenantTag()).isEqualTo("tenant_a");
        assertThat(user.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    @DisplayName("领域 → 实体：往返不丢字段，新建时 id 为 null 由库自增")
    void toEntityRoundTrips() {
        TenantUser user = TenantUser.create("bob", "鲍勃", "tenant_b");

        TenantUserEntity entity = converter.toEntity(user);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getUsername()).isEqualTo("bob");
        assertThat(entity.getDisplayName()).isEqualTo("鲍勃");
        assertThat(entity.getTenantTag()).isEqualTo("tenant_b");
        assertThat(entity.getCreatedAt()).isEqualTo(user.createdAt());
        assertThat(converter.toDomain(entity).username()).isEqualTo("bob");
    }

    @Test
    @DisplayName("已有 id 的领域对象转实体时 id 要带上：漏了的话 update 会当成新增插一条")
    void toEntityKeepsExistingId() {
        TenantUser user = new TenantUser(9L, "carol", "卡罗", "tenant_b",
                Instant.parse("2026-01-01T00:00:00Z"));

        TenantUserEntity entity = converter.toEntity(user);

        assertThat(entity.getId()).isEqualTo(9L);
        assertThat(converter.toDomain(entity)).isEqualTo(user);
    }
}
