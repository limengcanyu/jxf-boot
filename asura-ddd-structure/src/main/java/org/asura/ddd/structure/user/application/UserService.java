package org.asura.ddd.structure.user.application;

import org.asura.ddd.structure.user.api.UserApi;
import org.asura.ddd.structure.user.application.dto.RegisterUserCommand;
import org.asura.ddd.structure.user.application.dto.UpdateUserProfileCommand;
import org.asura.ddd.structure.user.domain.exception.DuplicateAccountException;
import org.asura.ddd.structure.user.domain.exception.UserNotFoundException;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户应用服务。
 * <p>
 * 应用层的职责只有三件：开事务、编排领域对象与仓储、把结果交回调用方。
 * 业务规则（用户名格式、邮箱唯一之外的字段校验）都在 {@link User} 里，这里不重复写。
 * <p>
 * 它同时实现 {@link UserApi}，供订单模块同步校验用户——同一个类两种身份，
 * 但外部只能通过 api 接口拿到"是否存在/可用"，拿不到聚合本身。
 */
@Service
public class UserService implements UserApi {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public User register(RegisterUserCommand command) {
        if (userRepository.findByUsername(command.username()).isPresent()) {
            throw new DuplicateAccountException("用户名", command.username());
        }
        if (userRepository.findByEmail(command.email()).isPresent()) {
            throw new DuplicateAccountException("邮箱", command.email());
        }
        User user = User.register(command.username(), command.email(), command.phoneNumber(), command.address());
        return userRepository.save(user);
    }

    @Transactional
    public User updateProfile(String userId, UpdateUserProfileCommand command) {
        User user = require(userId);
        userRepository.findByEmail(command.email())
                .filter(existing -> !existing.id().equals(userId))
                .ifPresent(existing -> {
                    throw new DuplicateAccountException("邮箱", command.email());
                });
        user.updateProfile(command.email(), command.phoneNumber(), command.address());
        return userRepository.save(user);
    }

    @Transactional
    public User setEnabled(String userId, boolean enabled) {
        User user = require(userId);
        if (enabled) {
            user.enable();
        } else {
            user.disable();
        }
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public User require(String userId) {
        return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public void requireActive(String userId) {
        require(userId).requireEnabled();
    }
}
