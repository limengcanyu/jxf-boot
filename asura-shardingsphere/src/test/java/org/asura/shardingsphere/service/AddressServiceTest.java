package org.asura.shardingsphere.service;

import java.util.List;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.domain.repository.AddressRepository;
import org.asura.shardingsphere.service.dto.CreateAddressCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    @Mock
    AddressRepository addressRepository;

    @InjectMocks
    AddressService addressService;

    @Test
    void addWritesOnceForBroadcastTable() {
        when(addressRepository.save(any(Address.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, Address.class).withId(6L));

        Address saved = addressService.add(new CreateAddressCommand(2L, "路 2 号"));

        assertThat(saved.id()).isEqualTo(6L);
        assertThat(saved.userId()).isEqualTo(2L);
    }

    @Test
    void listAndCountDelegate() {
        List<Address> addresses = List.of(new Address(1L, 2L, "路 2 号"));
        when(addressRepository.findAll()).thenReturn(addresses);
        when(addressRepository.count()).thenReturn(1L);

        assertThat(addressService.findAll()).isSameAs(addresses);
        assertThat(addressService.count()).isEqualTo(1L);
    }
}
