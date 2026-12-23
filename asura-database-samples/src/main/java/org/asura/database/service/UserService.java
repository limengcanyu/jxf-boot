package org.asura.database.service;

import java.util.List;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.util.IdGenerator;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 阻塞式用户服务。JDBC / JPA / jOOQ 三个 profile 共用。
 */
@Service
@Profile("!r2dbc")
public class UserService {

    private final UserRepository repository;

    private final IdGenerator idGenerator;

    public UserService(UserRepository repository, IdGenerator idGenerator) {
        this.repository = repository;
        this.idGenerator = idGenerator;
    }

    public List<User> findAll() {
        return repository.findAll();
    }

    public User require(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("用户不存在：" + id));
    }

    public long count() {
        return repository.count();
    }

    @Transactional
    public User create(CreateUserCommand command) {
        repository.findByEmail(command.email()).ifPresent(existing -> {
            throw new ConflictException("邮箱已存在：" + command.email());
        });
        User user = new User(idGenerator.next(), command.name(), command.age(), command.email());
        repository.insert(user);
        return user;
    }

    /**
     * 改邮箱撞车要在这里定成 409，而不是留给数据库唯一索引。
     *
     * <p>各家的异常翻译层不一样：JDBC/jOOQ 把 1062 翻成 {@code DuplicateKeyException}（handler 判 409，
     * 文案是写死的"email 已存在，请换一个邮箱"），JPA 只给出父类
     * {@code DataIntegrityViolationException}（判 400「长度超出或违反约束」）。
     * 同一份请求，两个状态码、两套文案——正是这个模块要讲的差异。服务层先查一次，四套实现的状态码和
     * 文案就都一样；并发下漏网的仍由数据库拦，见 {@code JpaUserRepository#update}。
     */
    @Transactional
    public User update(Long id, CreateUserCommand command) {
        require(id);
        repository.findByEmail(command.email())
                .filter(existing -> !existing.id().equals(id))
                .ifPresent(existing -> {
                    throw new ConflictException("邮箱已存在：" + command.email());
                });
        User user = new User(id, command.name(), command.age(), command.email());
        if (repository.update(user) == 0) {
            throw new ResourceNotFoundException("用户不存在：" + id);
        }
        return require(id);
    }

    @Transactional
    public void delete(Long id) {
        if (repository.deleteById(id) == 0) {
            throw new ResourceNotFoundException("用户不存在：" + id);
        }
    }
}
