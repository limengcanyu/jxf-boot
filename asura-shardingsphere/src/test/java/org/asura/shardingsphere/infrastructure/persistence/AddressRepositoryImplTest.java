package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.infrastructure.persistence.entity.AddressEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.AddressMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AddressRepositoryImplTest {

    @Mock
    AddressMapper addressMapper;

    AddressRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        repository = new AddressRepositoryImpl(addressMapper);
    }

    @Test
    void saveWritesOnceEvenThoughItIsABroadcastTable() {
        when(addressMapper.insert(any(AddressEntity.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, AddressEntity.class).setAddressId(3L);
            return 1;
        });

        Address saved = repository.save(Address.create(1L, "路 1 号"));

        assertThat(saved.id()).isEqualTo(3L);
        assertThat(saved.detail()).isEqualTo("路 1 号");
    }

    @Test
    void findAllMapsEveryRow() {
        AddressEntity entity = new AddressEntity();
        entity.setAddressId(1L);
        entity.setUserId(2L);
        entity.setDetail("路 2 号");
        when(addressMapper.selectList(any())).thenReturn(List.of(entity));

        assertThat(repository.findAll()).singleElement().extracting(Address::detail).isEqualTo("路 2 号");
    }

    @Test
    void countTreatsNullAsZero() {
        when(addressMapper.selectCount(any())).thenReturn(null, 2L);

        assertThat(repository.count()).isZero();
        assertThat(repository.count()).isEqualTo(2L);
    }
}
