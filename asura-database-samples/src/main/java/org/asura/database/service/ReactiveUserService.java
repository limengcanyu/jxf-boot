package org.asura.database.service;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.ReactiveUserRepository;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.support.IdGenerator;
import org.asura.database.support.exception.ConflictException;
import org.asura.database.support.exception.ResourceNotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 响应式用户服务。r2dbc profile 专用，全链路不阻塞。
 */
@Service
@Profile("r2dbc")
public class ReactiveUserService {

    private final ReactiveUserRepository repository;

    private final IdGenerator idGenerator;

    public ReactiveUserService(ReactiveUserRepository repository, IdGenerator idGenerator) {
        this.repository = repository;
        this.idGenerator = idGenerator;
    }

    public Flux<User> findAll() {
        return repository.findAll();
    }

    public Mono<User> require(Long id) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(() -> new ResourceNotFoundException("用户不存在：" + id)));
    }

    public Mono<Long> count() {
        return repository.count();
    }

    public Mono<User> create(CreateUserCommand command) {
        // 唯一性检查与写入之间没有事务包裹：响应式事务要用 TransactionalOperator，
        // 这里不引入，说明见 README"上生产前要补的"
        return repository.findByEmail(command.email())
                .flatMap(existing -> Mono.<User>error(new ConflictException("邮箱已存在：" + command.email())))
                .switchIfEmpty(Mono.defer(() -> {
                    User user = new User(idGenerator.next(), command.name(), command.age(), command.email());
                    return repository.insert(user).thenReturn(user);
                }));
    }

    public Mono<User> update(Long id, CreateUserCommand command) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(() -> new ResourceNotFoundException("用户不存在：" + id)))
                .flatMap(existing -> repository.update(new User(id, command.name(), command.age(), command.email())))
                .flatMap(affected -> affected == 0
                        ? Mono.error(new ResourceNotFoundException("用户不存在：" + id))
                        : repository.findById(id));
    }

    public Mono<Void> delete(Long id) {
        return repository.deleteById(id)
                .flatMap(affected -> affected == 0
                        ? Mono.error(new ResourceNotFoundException("用户不存在：" + id))
                        : Mono.empty());
    }
}
