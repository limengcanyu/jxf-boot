package org.asura.shardingsphere.service;

import java.util.List;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.domain.repository.CustomerRepository;
import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
import org.asura.shardingsphere.support.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 客户用例。加密规格下手机号是逻辑列，业务侧看到的一直是明文。
 */
@Service
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    public Customer register(CreateCustomerCommand command) {
        return customerRepository.save(Customer.create(command.name(), command.mobile()));
    }

    public Customer require(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("客户不存在：" + id));
    }

    public Customer findByMobile(String mobile) {
        return customerRepository.findByMobile(mobile)
                .orElseThrow(() -> new ResourceNotFoundException("手机号未注册：" + mobile));
    }

    public List<Customer> findAll() {
        return customerRepository.findAll();
    }

    public long count() {
        return customerRepository.count();
    }
}
