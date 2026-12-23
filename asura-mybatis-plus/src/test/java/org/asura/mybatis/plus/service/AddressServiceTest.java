package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.AddressRepository;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.service.dto.CreateAddressCommand;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 地址用例：地址只能挂在存在的用户下，这条约束由服务层保证，不能指望前端传对 userId。 */
class AddressServiceTest {

    private final AddressRepository addressRepository = mock(AddressRepository.class);

    private final UserService userService = mock(UserService.class);

    private final AddressService service = new AddressService(addressRepository, userService);

    @Test
    void addChecksOwnerThenSaves() {
        when(userService.require(7L)).thenReturn(user(7L));
        when(addressRepository.save(any(Address.class))).thenAnswer(invocation -> {
            Address candidate = invocation.getArgument(0);
            return Address.reconstruct(11L, candidate.userId(), candidate.receiver(), candidate.phone(),
                    candidate.detail(), LocalDateTime.now(), LocalDateTime.now());
        });

        Address saved = service.add(7L, new CreateAddressCommand("张三", "13800138000", "文三路 100 号"));

        assertThat(saved.id()).isEqualTo(11L);
        assertThat(saved.userId()).isEqualTo(7L);
    }

    @Test
    void addFailsForUnknownOwnerWithoutWriting() {
        when(userService.require(404L)).thenThrow(new UserNotFoundException(404L));

        assertThatThrownBy(() -> service.add(404L, new CreateAddressCommand("张三", "13800138000", "地址")))
                .isInstanceOf(UserNotFoundException.class);
        verify(addressRepository, never()).save(any());
    }

    @Test
    void addValidatesPhoneBeforeWriting() {
        when(userService.require(7L)).thenReturn(user(7L));

        assertThatThrownBy(() -> service.add(7L, new CreateAddressCommand("张三", "abc", "地址")))
                .isInstanceOf(org.asura.mybatis.plus.exception.BadRequestException.class);
        verify(addressRepository, never()).save(any());
    }

    @Test
    void addRejectsDisabledOwnerWithoutWriting() {
        // requireActive() 早就写在领域对象里了，但没有任何用例调用它——
        // 结果是"禁用的账号照样能新增收货地址"
        LocalDateTime now = LocalDateTime.of(2024, 5, 1, 10, 0);
        when(userService.require(7L)).thenReturn(
                User.reconstruct(7L, "alice", 28, "alice@example.com", UserStatus.DISABLED, 1L, now, now));

        assertThatThrownBy(() -> service.add(7L, new CreateAddressCommand("张三", "13800138000", "地址")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("DISABLED");
        verify(addressRepository, never()).save(any());
    }

    @Test
    void listChecksOwnerThenReturnsAddresses() {
        when(userService.require(7L)).thenReturn(user(7L));
        Address home = Address.reconstruct(11L, 7L, "张三", "13800138000", "家",
                LocalDateTime.now(), LocalDateTime.now());
        when(addressRepository.findByUserId(7L)).thenReturn(List.of(home));

        assertThat(service.list(7L)).singleElement().extracting(Address::detail).isEqualTo("家");
    }

    private static User user(Long id) {
        LocalDateTime now = LocalDateTime.of(2024, 5, 1, 10, 0);
        return User.reconstruct(id, "alice", 28, "alice@example.com", UserStatus.ACTIVE, 0L, now, now);
    }
}