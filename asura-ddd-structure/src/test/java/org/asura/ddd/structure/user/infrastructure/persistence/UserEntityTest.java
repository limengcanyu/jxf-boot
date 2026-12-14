package org.asura.ddd.structure.user.infrastructure.persistence;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 用户表映射对象。 */
class UserEntityTest {

    @Test
    void accessorsRoundTripEveryColumn() {
        UserEntity entity = new UserEntity();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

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
        entity.setEnabled(true);
        entity.setVersion(3L);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        assertThat(entity.getId()).isEqualTo("u1");
        assertThat(entity.getUsername()).isEqualTo("alice");
        assertThat(entity.getEmail()).isEqualTo("alice@example.com");
        assertThat(entity.getPhoneCountryCode()).isEqualTo("+86");
        assertThat(entity.getPhoneNumber()).isEqualTo("13800138000");
        assertThat(entity.getAddressProvince()).isEqualTo("浙江省");
        assertThat(entity.getAddressCity()).isEqualTo("杭州市");
        assertThat(entity.getAddressDistrict()).isEqualTo("西湖区");
        assertThat(entity.getAddressDetail()).isEqualTo("文三路 100 号");
        assertThat(entity.getAddressZipCode()).isEqualTo("310000");
        assertThat(entity.getEnabled()).isTrue();
        assertThat(entity.getVersion()).isEqualTo(3L);
        assertThat(entity.getCreatedAt()).isEqualTo(now);
        assertThat(entity.getUpdatedAt()).isEqualTo(now);
    }
}