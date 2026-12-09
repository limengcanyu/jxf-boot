package org.asura.mybatis.plus.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.infrastructure.persistence.converter.UserConverter;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserMapper;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserSummaryRow;
import org.asura.mybatis.plus.support.PageResult;
import org.asura.mybatis.plus.support.exception.ConflictException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 用户仓储实现。
 * <p>
 * 两个关键点：
 * <ul>
 *   <li>更新时先按 id 读回实体再覆盖，保证 {@code @Version} 拿得到旧版本；
 *       若直接 new 一个只带主键的实体去 update，版本条件会失效。</li>
 *   <li>{@code updateById} 返回 0 就是"版本被别人改过"，直接 409，不做最后写入者赢。</li>
 * </ul>
 */
@Repository
public class UserRepositoryImpl implements UserRepository {

    private final UserMapper userMapper;

    public UserRepositoryImpl(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Override
    public User save(User user) {
        if (user.id() == null) {
            var entity = UserConverter.toNewEntity(user);
            try {
                userMapper.insert(entity);
            } catch (DuplicateKeyException e) {
                throw new ConflictException("用户名已被占用：" + user.username());
            }
            return findById(entity.getId()).orElseThrow();
        }
        var existing = userMapper.selectById(user.id());
        if (existing == null) {
            throw new ConflictException("用户已被并发删除，无法更新：" + user.id());
        }
        UserConverter.copy(user, existing);
        if (userMapper.updateById(existing) == 0) {
            throw new ConflictException("用户已被并发修改，请重试：" + user.id());
        }
        return findById(user.id()).orElseThrow();
    }

    @Override
    public Optional<User> findById(Long id) {
        return Optional.ofNullable(userMapper.selectById(id)).map(UserConverter::toDomain);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return userMapper.selectList(Wrappers.<UserEntity>lambdaQuery()
                        .eq(UserEntity::getUsername, username))
                .stream().findFirst().map(UserConverter::toDomain);
    }

    @Override
    public PageResult<User> search(String keyword, UserStatus status, int page, int size) {
        LambdaQueryWrapper<UserEntity> query = Wrappers.<UserEntity>lambdaQuery()
                .and(keyword != null && !keyword.isBlank(), wrapper -> wrapper
                        .like(UserEntity::getUsername, keyword)
                        .or()
                        .like(UserEntity::getEmail, keyword))
                .eq(status != null, UserEntity::getStatus, status == null ? null : status.name())
                .orderByDesc(UserEntity::getId);
        Page<UserEntity> request = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200));
        Page<UserEntity> result = userMapper.selectPage(request, query);
        List<User> users = result.getRecords().stream().map(UserConverter::toDomain).toList();
        return new PageResult<>(users, result.getCurrent(), result.getSize(), result.getTotal());
    }

    @Override
    public boolean deleteById(Long id) {
        return userMapper.deleteById(id) > 0;
    }

    @Override
    public PageResult<UserSummary> searchSummaries(String keyword, int page, int size) {
        Page<UserSummaryRow> request = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200));
        IPage<UserSummaryRow> result = userMapper.selectSummaryPage(request, keyword);
        List<UserSummary> summaries = result.getRecords().stream()
                .map(row -> new UserSummary(row.getId(), row.getUsername(), row.getAge(), row.getAddressCount()))
                .toList();
        return new PageResult<>(summaries, result.getCurrent(), result.getSize(), result.getTotal());
    }
}
