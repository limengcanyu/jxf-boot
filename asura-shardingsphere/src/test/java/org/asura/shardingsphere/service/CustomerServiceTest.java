package org.asura.shardingsphere.service;

import java.util.List;
import java.util.Optional;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.domain.repository.CustomerRepository;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    CustomerRepository customerRepository;

    @InjectMocks
    CustomerService customerService;

    @Test
    void registerPassesPlainMobileAndReturnsSaved() {
        when(customerRepository.save(any(Customer.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, Customer.class).withId(4L));

        Customer saved = customerService.register(new CreateCustomerCommand("张三", "13800001234"));

        assertThat(saved.id()).isEqualTo(4L);
        assertThat(saved.mobile()).isEqualTo("13800001234");
    }

    @Test
    void requireAndFindByMobileTranslateMissingRows() {
        when(customerRepository.findById(1L)).thenReturn(Optional.empty());
        when(customerRepository.findByMobile("13900002345")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> customerService.require(1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("1");
        assertThatThrownBy(() -> customerService.findByMobile("13900002345"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("13900002345");
    }

    @Test
    void findsExistingCustomerByIdAndMobile() {
        Customer customer = new Customer(2L, "李四", "13900002345");
        when(customerRepository.findById(2L)).thenReturn(Optional.of(customer));
        when(customerRepository.findByMobile("13900002345")).thenReturn(Optional.of(customer));

        assertThat(customerService.require(2L)).isSameAs(customer);
        assertThat(customerService.findByMobile("13900002345")).isSameAs(customer);
    }

    @Test
    void listAndCountDelegate() {
        List<Customer> customers = List.of(new Customer(1L, "张三", "13800001234"));
        when(customerRepository.findAll()).thenReturn(customers);
        when(customerRepository.count()).thenReturn(1L);

        assertThat(customerService.findAll()).isSameAs(customers);
        assertThat(customerService.count()).isEqualTo(1L);
    }
}
