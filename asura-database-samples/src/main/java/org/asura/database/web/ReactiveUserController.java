package org.asura.database.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.database.domain.User;
import org.asura.database.service.ReactiveUserService;
import org.asura.database.web.dto.CreateUserRequest;
import org.asura.database.web.dto.UserResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 用户接口（响应式版）。URL 与阻塞版分开（{@code /api/reactive/users}），因为它们返回的不是同一种东西。
 *
 * <p>Spring MVC 支持把 {@code Mono/Flux} 当作返回值（内部用 {@code ReactiveAdapterRegistry} 转成异步结果），
 * 所以 r2dbc 这套不需要换成 WebFlux 容器。
 */
@RestController
@RequestMapping("/api/reactive/users")
@Profile("r2dbc")
public class ReactiveUserController {

    private final ReactiveUserService userService;

    public ReactiveUserController(ReactiveUserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public Flux<UserResponse> findAll() {
        return userService.findAll().map(UserResponse::from);
    }

    @GetMapping("/count")
    public Mono<Long> count() {
        return userService.count();
    }

    @GetMapping("/{id}")
    public Mono<UserResponse> get(@PathVariable Long id) {
        return userService.require(id).map(UserResponse::from);
    }

    @PostMapping
    public Mono<ResponseEntity<UserResponse>> create(@Valid @RequestBody CreateUserRequest request) {
        return userService.create(request.toCommand()).map(ReactiveUserController::created);
    }

    @PutMapping("/{id}")
    public Mono<UserResponse> update(@PathVariable Long id, @Valid @RequestBody CreateUserRequest request) {
        return userService.update(id, request.toCommand()).map(UserResponse::from);
    }

    @DeleteMapping("/{id}")
    public Mono<ResponseEntity<Void>> delete(@PathVariable Long id) {
        return userService.delete(id).thenReturn(ResponseEntity.noContent().build());
    }

    private static ResponseEntity<UserResponse> created(User user) {
        return ResponseEntity.created(URI.create("/api/reactive/users/" + user.id()))
                .body(UserResponse.from(user));
    }
}
