package org.asura.database.service;

import java.util.List;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.support.IdGenerator;
import org.asura.database.support.exception.ConflictException;
import org.asura.database.support.exception.ResourceNotFoundException;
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

    @Transactional
    public User update(Long id, CreateUserCommand command) {
        require(id);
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
