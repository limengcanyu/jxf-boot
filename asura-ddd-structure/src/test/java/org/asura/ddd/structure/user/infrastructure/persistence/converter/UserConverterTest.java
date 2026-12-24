package org.asura.ddd.structure.user.infrastructure.persistence.converter;

import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.infrastructure.persistence.UserEntity;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 用户实体互转：地址被拆成五个列，转换时一个都不能丢。 */
class UserConverterTest {

    @Test
    void toDomainMapsEveryColumn() {
        User user = UserConverter.toDomain(entity(true));

        assertThat(user.id()).isEqualTo("u1");
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.email()).isEqualTo("alice@example.com");
        assertThat(user.phoneNumber().countryCode()).isEqualTo("+86");
        assertThat(user.phoneNumber().number()).isEqualTo("13800138000");
        assertThat(user.address().city()).isEqualTo("杭州市");
        assertThat(user.address().zipCode()).isEqualTo("310000");
        assertThat(user.enabled()).isTrue();
        assertThat(user.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }

    @Test
    void toDomainTreatsNullEnabledAsDisabled() {
        UserEntity entity = entity(true);
        entity.setEnabled(null);

        assertThat(UserConverter.toDomain(entity).enabled()).isFalse();
    }

    @Test
    void toNewEntityStartsAtVersionOne() {
        UserEntity entity = UserConverter.toNewEntity(user());

        assertThat(entity.getId()).isEqualTo("u1");
        assertThat(entity.getVersion()).isEqualTo(1L);
        assertThat(entity.getAddressDetail()).isEqualTo("文三路 100 号");
        assertThat(entity.getEnabled()).isTrue();
    }

    @Test
    void copyKeepsIdentityAndOverwritesMutableFields() {
        UserEntity entity = entity(true);
        entity.setVersion(7L);
        // 用户名与创建时间故意改成与内存对象不同的值：否则「没 copy」也能通过断言
        entity.setUsername("stale-name");
        entity.setCreatedAt(Instant.parse("2020-01-01T00:00:00Z"));
        User updated = User.reconstruct("u1", "alice", "alice2@example.com",
                org.asura.ddd.structure.user.domain.model.PhoneNumber.ofChina("13900139000"),
                new org.asura.ddd.structure.user.domain.model.Address("江苏省", "南京市", "鼓楼区",
                        "中山路 8 号", "210000"),
                false, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"));

        UserConverter.copy(updated, entity);

        assertThat(entity.getId()).isEqualTo("u1");
        assertThat(entity.getVersion()).isEqualTo(7L);
        assertThat(entity.getEmail()).isEqualTo("alice2@example.com");
        assertThat(entity.getPhoneNumber()).isEqualTo("13900139000");
        assertThat(entity.getUsername()).isEqualTo("alice");
        assertThat(entity.getAddressProvince()).isEqualTo("江苏省");
        assertThat(entity.getAddressCity()).isEqualTo("南京市");
        assertThat(entity.getAddressDistrict()).isEqualTo("鼓楼区");
        assertThat(entity.getAddressZipCode()).isEqualTo("210000");
        assertThat(entity.getEnabled()).isFalse();
        assertThat(entity.getCreatedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(entity.getUpdatedAt()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
    }

    private static UserEntity entity(boolean enabled) {
        UserEntity entity = new UserEntity();
        entity.setId("u1");
        entity.setUsername("alice");
        entity.setEmail("alice@example.com");
        entity.setPhoneCountryCode("+86");
        entity.setPhoneNumber("13800138000");
        entity.setAddressProvince("浙江省");
        entity.setAddressCity("杭州市");
        entity.setAddressDistrict("西湖区");
        entity.setAddressDetail("文三路 100 号");
        entity.setAddressZipCode("310000");
        entity.setEnabled(enabled);
        entity.setVersion(1L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private static User user() {
        return User.reconstruct("u1", "alice", "alice@example.com",
                org.asura.ddd.structure.user.domain.model.PhoneNumber.ofChina("13800138000"),
                new org.asura.ddd.structure.user.domain.model.Address("浙江省", "杭州市", "西湖区",
                        "文三路 100 号", "310000"),
                true, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
    }
}