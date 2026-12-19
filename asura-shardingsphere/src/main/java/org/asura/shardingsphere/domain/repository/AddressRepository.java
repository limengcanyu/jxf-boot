package org.asura.shardingsphere.domain.repository;

import java.util.List;

import org.asura.shardingsphere.domain.Address;

/**
 * 地址仓储（广播表）。
 */
public interface AddressRepository {

    Address save(Address address);

    List<Address> findAll();

    long count();
}
