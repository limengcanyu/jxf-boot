package org.asura.mybatis.plus.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.domain.repository.AddressRepository;
import org.asura.mybatis.plus.infrastructure.persistence.converter.AddressConverter;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AddressEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AddressMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class AddressRepositoryImpl implements AddressRepository {

    private final AddressMapper addressMapper;

    public AddressRepositoryImpl(AddressMapper addressMapper) {
        this.addressMapper = addressMapper;
    }

    @Override
    public Address save(Address address) {
        AddressEntity entity = AddressConverter.toEntity(address);
        addressMapper.insert(entity);
        return AddressConverter.toDomain(entity);
    }

    @Override
    public List<Address> findByUserId(Long userId) {
        return addressMapper.selectList(Wrappers.<AddressEntity>lambdaQuery()
                        .eq(AddressEntity::getUserId, userId)
                        .orderByAsc(AddressEntity::getId))
                .stream().map(AddressConverter::toDomain).toList();
    }
}
