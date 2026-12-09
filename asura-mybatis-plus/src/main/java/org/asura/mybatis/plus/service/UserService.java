package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.service.dto.CreateUserCommand;
import org.asura.mybatis.plus.service.dto.UpdateUserCommand;
import org.asura.mybatis.plus.service.exception.UserNotFoundException;
import org.asura.mybatis.plus.support.PageResult;
import org.asura.mybatis.plus.support.exception.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户用例。
 * <p>
 * 事务边界在这一层：领域对象不认识数据库，仓储只管单表读写，
 * "先查重再插入""改完要保证版本一致"这类跨步骤的完整性由服务负责。
 */
@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public User create(CreateUserCommand command) {
        userRepository.findByUsername(command.username()).ifPresent(existing -> {
            throw new ConflictException("用户名已被占用：" + command.username());
        });
        User user = User.register(command.username(), command.age(), command.email());
        return userRepository.save(user);
    }

    public User require(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    public PageResult<User> search(String keyword, UserStatus status, int page, int size) {
        return userRepository.search(keyword, status, page, size);
    }

    public PageResult<UserRepository.UserSummary> summaries(String keyword, int page, int size) {
        return userRepository.searchSummaries(keyword, page, size);
    }

    @Transactional
    public User updateProfile(Long id, UpdateUserCommand command) {
        User user = require(id);
        user.changeProfile(command.age(), command.email());
        return userRepository.save(user);
    }

    @Transactional
    public User changeStatus(Long id, boolean active) {
        User user = require(id);
        if (active) {
            user.enable();
        } else {
            user.disable();
        }
        return userRepository.save(user);
    }

    /** 逻辑删除：行还在，只是 {@code deleted} 置 1，之后的查询都会被插件自动加上条件。 */
    @Transactional
    public void delete(Long id) {
        require(id);
        if (!userRepository.deleteById(id)) {
            throw new UserNotFoundException(id);
        }
    }
}
