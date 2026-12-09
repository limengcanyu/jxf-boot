package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.domain.repository.CustomerRepository;
import org.asura.shardingsphere.infrastructure.persistence.converter.CustomerConverter;
import org.asura.shardingsphere.infrastructure.persistence.entity.CustomerEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.CustomerMapper;
import org.springframework.stereotype.Repository;

/**
 * 客户仓储实现。
 *
 * <p>{@link #findByMobile} 在加密规格下依然能命中：ShardingSphere 把 Equals 的参数加密后再比密文列。
 */
@Repository
public class CustomerRepositoryImpl implements CustomerRepository {

    private final CustomerMapper customerMapper;

    public CustomerRepositoryImpl(CustomerMapper customerMapper) {
        this.customerMapper = customerMapper;
    }

    @Override
    public Customer save(Customer customer) {
        CustomerEntity entity = CustomerConverter.toEntity(customer);
        customerMapper.insert(entity);
        return CustomerConverter.toDomain(entity);
    }

    @Override
    public Optional<Customer> findById(Long id) {
        return Optional.ofNullable(CustomerConverter.toDomain(customerMapper.selectById(id)));
    }

    @Override
    public Optional<Customer> findByMobile(String mobile) {
        List<CustomerEntity> entities = customerMapper.selectList(
                Wrappers.<CustomerEntity>lambdaQuery().eq(CustomerEntity::getMobile, mobile));
        return entities.stream().findFirst().map(CustomerConverter::toDomain);
    }

    @Override
    public List<Customer> findAll() {
        return customerMapper.selectList(null).stream().map(CustomerConverter::toDomain).toList();
    }

    @Override
    public long count() {
        Long total = customerMapper.selectCount(null);
        return total == null ? 0L : total;
    }
}
