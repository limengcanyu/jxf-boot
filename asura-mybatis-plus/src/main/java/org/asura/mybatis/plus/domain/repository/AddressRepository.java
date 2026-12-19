package org.asura.mybatis.plus.domain.repository;

import org.asura.mybatis.plus.domain.Address;

import java.util.List;

public interface AddressRepository {

    Address save(Address address);

    List<Address> findByUserId(Long userId);
}
