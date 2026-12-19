package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.domain.repository.AddressRepository;
import org.asura.shardingsphere.infrastructure.persistence.converter.AddressConverter;
import org.asura.shardingsphere.infrastructure.persistence.entity.AddressEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.AddressMapper;
import org.springframework.stereotype.Repository;

/**
 * 地址仓储实现。广播表的"一次写入、多库落地"由 ShardingSphere 完成，这里只写一次。
 */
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
    public List<Address> findAll() {
        return addressMapper.selectList(null).stream().map(AddressConverter::toDomain).toList();
    }

    @Override
    public long count() {
        Long total = addressMapper.selectCount(null);
        return total == null ? 0L : total;
    }
}
