package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.infrastructure.persistence.entity.AddressEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AddressConverterTest {

    @Test
    void roundTripKeepsEveryField() {
        Address address = new Address(5L, 2L, "路 5 号");

        assertThat(AddressConverter.toDomain(AddressConverter.toEntity(address))).isEqualTo(address);
    }

    @Test
    void nullEntityConvertsToNull() {
        assertThat(AddressConverter.toDomain(null)).isNull();
        assertThat(AddressConverter.toEntity(Address.create(1L, "路 1 号")).getAddressId()).isNull();
    }

    @Test
    void entityWithoutIdStillConverts() {
        AddressEntity entity = AddressConverter.toEntity(Address.create(1L, "路 1 号"));

        assertThat(AddressConverter.toDomain(entity).id()).isNull();
    }
}
