package org.asura.shardingsphere.service;

import java.util.List;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.domain.repository.AddressRepository;
import org.asura.shardingsphere.service.dto.CreateAddressCommand;
import org.springframework.stereotype.Service;

/**
 * 地址用例。广播表下写入一次、每个物理库各一条，读取时按单库查即可。
 */
@Service
public class AddressService {

    private final AddressRepository addressRepository;

    public AddressService(AddressRepository addressRepository) {
        this.addressRepository = addressRepository;
    }

    public Address add(CreateAddressCommand command) {
        return addressRepository.save(Address.create(command.userId(), command.detail()));
    }

    public List<Address> findAll() {
        return addressRepository.findAll();
    }

    public long count() {
        return addressRepository.count();
    }
}
