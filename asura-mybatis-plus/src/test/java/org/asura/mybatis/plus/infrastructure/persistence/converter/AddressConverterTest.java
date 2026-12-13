package org.asura.mybatis.plus.infrastructure.persistence.converter;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AddressEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class AddressConverterTest {

    @Test
    void toDomainMapsEveryColumn() {
        AddressEntity entity = new AddressEntity();
        entity.setId(11L);
        entity.setUserId(7L);
        entity.setReceiver("张三");
        entity.setPhone("13800138000");
        entity.setDetail("文三路 100 号");
        entity.setCreatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
        entity.setUpdatedAt(LocalDateTime.of(2024, 5, 2, 10, 0));

        Address address = AddressConverter.toDomain(entity);

        assertThat(address.id()).isEqualTo(11L);
        assertThat(address.userId()).isEqualTo(7L);
        assertThat(address.receiver()).isEqualTo("张三");
        assertThat(address.phone()).isEqualTo("13800138000");
        assertThat(address.detail()).isEqualTo("文三路 100 号");
        assertThat(address.createdAt()).isEqualTo(LocalDateTime.of(2024, 5, 1, 10, 0));
        assertThat(address.updatedAt()).isEqualTo(LocalDateTime.of(2024, 5, 2, 10, 0));
    }

    @Test
    void toEntityDoesNotInventTimestamps() {
        Address address = Address.create(7L, "张三", "13800138000", "文三路 100 号");

        AddressEntity entity = AddressConverter.toEntity(address);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getUserId()).isEqualTo(7L);
        // 时间由 MetaObjectHandler 填充，转换器不该自己写一遍
        assertThat(entity.getCreatedAt()).isNull();
        assertThat(entity.getUpdatedAt()).isNull();
    }
}