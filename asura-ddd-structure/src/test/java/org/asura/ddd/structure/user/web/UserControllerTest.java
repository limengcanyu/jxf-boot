package org.asura.ddd.structure.user.web;

import org.asura.ddd.structure.user.application.UserService;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.web.dto.AddressRequest;
import org.asura.ddd.structure.user.web.dto.RegisterUserRequest;
import org.asura.ddd.structure.user.web.dto.UpdateProfileRequest;
import org.asura.ddd.structure.user.web.dto.UserResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 用户接口：请求体翻译成值对象/命令，视图只回必要字段。 */
class UserControllerTest {

    private UserService service;
    private UserController controller;

    @BeforeEach
    void setUp() {
        service = mock(UserService.class);
        controller = new UserController(service);
    }

    @Test
    void registerBuildsPhoneNumberAndAddressFromRequest() {
        when(service.register(any())).thenReturn(user(true));

        UserResponse response = controller.register(registerRequest("alice", "alice@example.com"));

        assertThat(response.username()).isEqualTo("alice");
        assertThat(response.countryCode()).isEqualTo("+86");
        assertThat(response.address().city()).isEqualTo("杭州市");
        assertThat(response.enabled()).isTrue();

        ArgumentCaptor<org.asura.ddd.structure.user.application.dto.RegisterUserCommand> captor =
                ArgumentCaptor.forClass(org.asura.ddd.structure.user.application.dto.RegisterUserCommand.class);
        verify(service).register(captor.capture());
        assertThat(captor.getValue().phoneNumber().number()).isEqualTo("13800138000");
        assertThat(captor.getValue().address().zipCode()).isEqualTo("310000");
    }

    @Test
    void getMapsUserToView() {
        when(service.require("u1")).thenReturn(user(true));

        assertThat(controller.get("u1").id()).isEqualTo("u1");
    }

    @Test
    void updateProfilePassesEmailPhoneAndAddress() {
        when(service.updateProfile(eq("u1"), any())).thenReturn(user(false));

        UserResponse response = controller.updateProfile("u1", new UpdateProfileRequest("alice2@example.com",
                "+86", "13900139000", address()));

        assertThat(response.enabled()).isFalse();
        ArgumentCaptor<org.asura.ddd.structure.user.application.dto.UpdateUserProfileCommand> captor =
                ArgumentCaptor.forClass(org.asura.ddd.structure.user.application.dto.UpdateUserProfileCommand.class);
        verify(service).updateProfile(eq("u1"), captor.capture());
        assertThat(captor.getValue().email()).isEqualTo("alice2@example.com");
        assertThat(captor.getValue().phoneNumber().number()).isEqualTo("13900139000");
    }

    @Test
    void disableAndEnableAskForTheOppositeFlag() {
        when(service.setEnabled("u1", false)).thenReturn(user(false));
        when(service.setEnabled("u1", true)).thenReturn(user(true));

        assertThat(controller.disable("u1").enabled()).isFalse();
        assertThat(controller.enable("u1").enabled()).isTrue();
    }

    private static RegisterUserRequest registerRequest(String username, String email) {
        return new RegisterUserRequest(username, email, "+86", "13800138000", address());
    }

    private static AddressRequest address() {
        return new AddressRequest("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000");
    }

    private static User user(boolean enabled) {
        return User.reconstruct("u1", "alice", "alice@example.com", PhoneNumber.ofChina("13800138000"),
                new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"), enabled,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
    }
}