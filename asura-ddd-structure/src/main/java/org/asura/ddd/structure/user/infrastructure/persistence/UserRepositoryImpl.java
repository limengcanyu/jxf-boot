package org.asura.ddd.structure.user.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.domain.repository.UserRepository;
import org.asura.ddd.structure.user.infrastructure.persistence.converter.UserConverter;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 用户仓储实现。
 * <p>
 * 更新走"读回实体 → 覆盖字段 → updateById"：版本号由 MyBatis-Plus 的乐观锁拦截器维护，
 * 影响行数为 0 说明期间被别人改过，直接 409 让调用方重试，而不是静默覆盖。
 */
@Repository
public class UserRepositoryImpl implements UserRepository {

    private final UserMapper userMapper;

    public UserRepositoryImpl(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public Optional<User> findById(String id) {
        return Optional.ofNullable(userMapper.selectById(id)).map(UserConverter::toDomain);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return findOne(Wrappers.<UserEntity>lambdaQuery().eq(UserEntity::getUsername, username));
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return findOne(Wrappers.<UserEntity>lambdaQuery().eq(UserEntity::getEmail, email));
    }

    @Override
    public User save(User user) {
        UserEntity existing = userMapper.selectById(user.id());
        if (existing == null) {
            userMapper.insert(UserConverter.toNewEntity(user));
            return user;
        }
        UserConverter.copy(user, existing);
        if (userMapper.updateById(existing) == 0) {
            throw new ConflictException("用户已被并发修改，请重试：" + user.id());
        }
        return user;
    }

    private Optional<User> findOne(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserEntity> query) {
        return userMapper.selectList(query).stream().findFirst().map(UserConverter::toDomain);
    }
}
