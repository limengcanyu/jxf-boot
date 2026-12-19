package org.asura.shardingsphere.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.shardingsphere.domain.Customer;

/**
 * 客户仓储（加密列）。
 */
public interface CustomerRepository {

    Customer save(Customer customer);

    Optional<Customer> findById(Long id);

    Optional<Customer> findByMobile(String mobile);

    List<Customer> findAll();

    long count();
}
