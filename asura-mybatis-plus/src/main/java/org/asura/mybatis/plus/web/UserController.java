package org.asura.mybatis.plus.web;

import jakarta.validation.Valid;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.service.UserService;
import org.asura.mybatis.plus.service.dto.CreateUserCommand;
import org.asura.mybatis.plus.service.dto.UpdateUserCommand;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.asura.mybatis.plus.web.dto.CreateUserRequest;
import org.asura.mybatis.plus.web.dto.UpdateUserRequest;
import org.asura.mybatis.plus.web.dto.UserResponse;
import org.asura.mybatis.plus.web.dto.UserSummaryResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户接口。
 * <p>
 * 老代码用四个 {@code GET /user/save|update|query|delete} 完成增删改查——GET 带副作用，
 * 预取、爬虫、浏览器回退都会真的改数据。这里按语义换成 POST/PUT/DELETE。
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
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return UserResponse.from(userService.create(
                new CreateUserCommand(request.username(), request.age(), request.email())));
    }

    @GetMapping("/{id}")
    public UserResponse get(@PathVariable Long id) {
        return UserResponse.from(userService.require(id));
    }

    @GetMapping
    public PageResult<UserResponse> search(@RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) UserStatus status,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return userService.search(keyword, status, page, size).map(UserResponse::from);
    }

    /** 走 XML 里的 LEFT JOIN + GROUP BY，返回"用户 + 地址数量"。 */
    @GetMapping("/summaries")
    public PageResult<UserSummaryResponse> summaries(@RequestParam(required = false) String keyword,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        return userService.summaries(keyword, page, size).map(UserSummaryResponse::from);
    }

    @PutMapping("/{id}")
    public UserResponse update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request) {
        return UserResponse.from(userService.updateProfile(id, new UpdateUserCommand(request.age(), request.email())));
    }

    @PostMapping("/{id}/disable")
    public UserResponse disable(@PathVariable Long id) {
        return UserResponse.from(userService.changeStatus(id, false));
    }

    @PostMapping("/{id}/enable")
    public UserResponse enable(@PathVariable Long id) {
        return UserResponse.from(userService.changeStatus(id, true));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        userService.delete(id);
    }
}
