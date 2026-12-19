package org.asura.mybatisplus.druid.dynamic.datasource.web;

import jakarta.validation.Valid;
import org.asura.mybatisplus.druid.dynamic.datasource.service.TenantUserService;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.CreateUserCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.CreateUserRequest;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.UserResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 当前租户库上的用户接口。租户由请求头 {@code X-Tenant-Id} 决定，URL 里不出现租户。
 */
@RestController
@RequestMapping("/api/users")
public class TenantUserController {

    private final TenantUserService userService;

    public TenantUserController(TenantUserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public List<UserResponse> list() {
        return userService.list().stream().map(UserResponse::from).toList();
    }

    @GetMapping("/count")
    public CountResponse count() {
        return new CountResponse(userService.count());
    }

    @GetMapping("/{id}")
    public UserResponse get(@PathVariable Long id) {
        return UserResponse.from(userService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return UserResponse.from(userService.create(
                new CreateUserCommand(request.username(), request.displayName())));
    }

    public record CountResponse(long count) {
    }
}
