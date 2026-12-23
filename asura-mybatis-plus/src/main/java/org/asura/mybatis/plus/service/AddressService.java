package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.repository.AddressRepository;
import org.asura.mybatis.plus.service.dto.CreateAddressCommand;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AddressService {

    private final AddressRepository addressRepository;
    private final UserService userService;

    public AddressService(AddressRepository addressRepository, UserService userService) {
        this.addressRepository = addressRepository;
        this.userService = userService;
    }

    @Transactional
    public Address add(Long userId, CreateAddressCommand command) {
        User owner = userService.require(userId);
        // 禁用账号还能新增收货地址，等于"停用的账户仍在下单"——状态检查必须在这里，
        // 而不能指望调用方先自己判断
        owner.requireActive();
        return addressRepository.save(Address.create(userId, command.receiver(), command.phone(), command.detail()));
    }

    public List<Address> list(Long userId) {
        userService.require(userId);
        return addressRepository.findByUserId(userId);
    }
}
