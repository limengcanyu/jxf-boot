package org.asura.ddd.structure.user.web;

import jakarta.validation.Valid;
import org.asura.ddd.structure.user.application.UserService;
import org.asura.ddd.structure.user.application.dto.RegisterUserCommand;
import org.asura.ddd.structure.user.application.dto.UpdateUserProfileCommand;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.web.dto.AddressRequest;
import org.asura.ddd.structure.user.web.dto.RegisterUserRequest;
import org.asura.ddd.structure.user.web.dto.UpdateProfileRequest;
import org.asura.ddd.structure.user.web.dto.UserResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户接口。
 * <p>
 * 控制器只做三件事：接参数、把请求体翻译成命令、把聚合翻译成视图。
 * 任何 if/else 的业务判断出现在这里，都是分层要出问题的信号。
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterUserRequest request) {
        User user = userService.register(new RegisterUserCommand(
                request.username(), request.email(),
                new PhoneNumber(request.countryCode(), request.phoneNumber()),
                toAddress(request.address())));
        return UserResponse.from(user);
    }

    @GetMapping("/{id}")
    public UserResponse get(@PathVariable String id) {
        return UserResponse.from(userService.require(id));
    }

    @PutMapping("/{id}")
    public UserResponse updateProfile(@PathVariable String id, @Valid @RequestBody UpdateProfileRequest request) {
        User user = userService.updateProfile(id, new UpdateUserProfileCommand(
                request.email(),
                new PhoneNumber(request.countryCode(), request.phoneNumber()),
                toAddress(request.address())));
        return UserResponse.from(user);
    }

    @PostMapping("/{id}/disable")
    public UserResponse disable(@PathVariable String id) {
        return UserResponse.from(userService.setEnabled(id, false));
    }

    @PostMapping("/{id}/enable")
    public UserResponse enable(@PathVariable String id) {
        return UserResponse.from(userService.setEnabled(id, true));
    }

    private static Address toAddress(AddressRequest request) {
        return new Address(request.province(), request.city(), request.district(),
                request.detail(), request.zipCode());
    }
}
