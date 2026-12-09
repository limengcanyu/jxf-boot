package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.infrastructure.persistence.entity.CustomerEntity;

/**
 * 客户互转。手机号在库里是密文，转换这一层看不到差异。
 */
public final class CustomerConverter {

    private CustomerConverter() {
    }

    public static Customer toDomain(CustomerEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Customer(entity.getCustomerId(), entity.getName(), entity.getMobile());
    }

    public static CustomerEntity toEntity(Customer customer) {
        CustomerEntity entity = new CustomerEntity();
        entity.setCustomerId(customer.id());
        entity.setName(customer.name());
        entity.setMobile(customer.mobile());
        return entity;
    }
}
