package org.asura.mybatis.plus.infrastructure.persistence;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AddressEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AddressMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AddressRepositoryImplTest {

    private final AddressMapper addressMapper = mock(AddressMapper.class);

    private final AddressRepositoryImpl repository = new AddressRepositoryImpl(addressMapper);

    @Test
    void saveReturnsDomainCarryingTheGeneratedId() {
        when(addressMapper.insert(any(AddressEntity.class))).thenAnswer(invocation -> {
            AddressEntity entity = invocation.getArgument(0);
            entity.setId(11L);
            entity.setCreatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
            entity.setUpdatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
            return 1;
        });

        Address saved = repository.save(Address.create(7L, "张三", "13800138000", "文三路 100 号"));

        assertThat(saved.id()).isEqualTo(11L);
        assertThat(saved.userId()).isEqualTo(7L);
        assertThat(saved.createdAt()).isEqualTo(LocalDateTime.of(2024, 5, 1, 10, 0));
    }

    @Test
    void findByUserIdMapsRowsInQueryOrder() {
        when(addressMapper.selectList(any())).thenReturn(List.of(
                addressEntity(12L, "公司"), addressEntity(11L, "家")));

        List<Address> addresses = repository.findByUserId(7L);

        assertThat(addresses).extracting(Address::id).containsExactly(12L, 11L);
        assertThat(addresses).extracting(Address::detail).containsExactly("公司地址", "家地址");
        verify(addressMapper).selectList(any());
    }

    private static AddressEntity addressEntity(Long id, String detail) {
        AddressEntity entity = new AddressEntity();
        entity.setId(id);
        entity.setUserId(7L);
        entity.setReceiver("张三");
        entity.setPhone("13800138000");
        entity.setDetail(detail + "地址");
        entity.setCreatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
        entity.setUpdatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
        return entity;
    }
}