package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.infrastructure.persistence.entity.CustomerEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.CustomerMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerRepositoryImplTest {

    @Mock
    CustomerMapper customerMapper;

    CustomerRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        repository = new CustomerRepositoryImpl(customerMapper);
    }

    @Test
    void saveReturnsPlainMobileFromEntity() {
        when(customerMapper.insert(any(CustomerEntity.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, CustomerEntity.class).setCustomerId(5L);
            return 1;
        });

        Customer saved = repository.save(Customer.create("张三", "13800001234"));

        assertThat(saved.id()).isEqualTo(5L);
        assertThat(saved.mobile()).isEqualTo("13800001234");
    }

    @Test
    void findByIdToleratesMissingRow() {
        when(customerMapper.selectById(1L)).thenReturn(entity(1L));
        when(customerMapper.selectById(2L)).thenReturn(null);

        assertThat(repository.findById(1L)).map(Customer::name).hasValue("张三");
        assertThat(repository.findById(2L)).isEmpty();
    }

    @Test
    void findByMobileReturnsFirstHitOrEmpty() {
        when(customerMapper.selectList(any())).thenReturn(List.of(entity(1L)), List.of());

        assertThat(repository.findByMobile("13800001234")).map(Customer::id).hasValue(1L);
        assertThat(repository.findByMobile("13900002345")).isEmpty();
    }

    @Test
    void findAllMapsEveryRow() {
        when(customerMapper.selectList(any())).thenReturn(List.of(entity(1L), entity(2L)));

        assertThat(repository.findAll()).hasSize(2);
    }

    @Test
    void countTreatsNullAsZero() {
        when(customerMapper.selectCount(any())).thenReturn(null, 4L);

        assertThat(repository.count()).isZero();
        assertThat(repository.count()).isEqualTo(4L);
        verify(customerMapper, org.mockito.Mockito.times(2)).selectCount(any());
    }

    private static CustomerEntity entity(Long id) {
        CustomerEntity entity = new CustomerEntity();
        entity.setCustomerId(id);
        entity.setName("张三");
        entity.setMobile("13800001234");
        return entity;
    }
}
