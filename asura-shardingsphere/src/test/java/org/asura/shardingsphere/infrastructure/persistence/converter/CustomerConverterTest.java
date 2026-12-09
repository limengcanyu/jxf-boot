package org.asura.shardingsphere.infrastructure.persistence.converter;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.infrastructure.persistence.entity.CustomerEntity;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 客户互转：应用层只认明文手机号，密文由 ShardingSphere 在 SQL 层改写，转换器不参与。
 */
class CustomerConverterTest {

    @Test
    void roundTripKeepsPlainMobile() {
        Customer customer = new Customer(1L, "张三", "13800001234");

        Customer back = CustomerConverter.toDomain(CustomerConverter.toEntity(customer));

        assertThat(back).isEqualTo(customer);
        assertThat(back.mobile()).isEqualTo("13800001234");
    }

    @Test
    void nullEntityConvertsToNull() {
        assertThat(CustomerConverter.toDomain(null)).isNull();
        assertThat(CustomerConverter.toEntity(Customer.create("李四", "13900002345")).getCustomerId()).isNull();
    }
}
