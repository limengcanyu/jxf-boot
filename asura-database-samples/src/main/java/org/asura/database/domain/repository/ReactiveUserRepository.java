package org.asura.database.domain.repository;

import org.asura.database.domain.User;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 响应式仓储契约。
 *
 * <p>它不能和 {@link UserRepository} 合成一个接口：响应式返回值是 {@code Mono/Flux}，
 * 塞进阻塞接口只能在调用方 {@code block()}，那就把响应式又退化成了阻塞。两套契约是真实约束，不是偷懒。
 */
public interface ReactiveUserRepository {

    Flux<User> findAll();

    Mono<User> findById(Long id);

    Mono<User> findByEmail(String email);

    /**
     * 受影响行数。R2DBC 的 {@code rowsUpdated()} 给的是 {@code Long}，不是 {@code Integer}，
     * 所以响应式契约的写操作返回 Long——两套契约连"影响行数的类型"都不一样。
     */
    Mono<Long> insert(User user);

    Mono<Long> update(User user);

    Mono<Long> deleteById(Long id);

    Mono<Long> count();
}
