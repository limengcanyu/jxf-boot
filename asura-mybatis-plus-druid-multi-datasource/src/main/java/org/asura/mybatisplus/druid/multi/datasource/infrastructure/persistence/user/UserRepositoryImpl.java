package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.UserRepository;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.converter.UserConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.entity.UserEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.mapper.UserMapper;
import org.springframework.stereotype.Repository;

/**
 * 用户库的仓储实现。它不切库：切库由 {@code UserService} 的方法级 {@code @UseDataSource} 负责，
 * 这样事务和切库的先后顺序才是对的。
 */
@Repository
public class UserRepositoryImpl implements UserRepository {

    private final UserMapper mapper;

    private final UserConverter converter;

    public UserRepositoryImpl(UserMapper mapper, UserConverter converter) {
        this.mapper = mapper;
        this.converter = converter;
    }

    @Override
    public Optional<User> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(converter::toDomain);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return Optional.ofNullable(mapper.selectOne(Wrappers.<UserEntity>lambdaQuery()
                        .eq(UserEntity::getUsername, username)))
                .map(converter::toDomain);
    }

    @Override
    public List<User> findAll() {
        return mapper.selectList(Wrappers.<UserEntity>lambdaQuery()
                        .orderByAsc(UserEntity::getId))
                .stream()
                .map(converter::toDomain)
                .toList();
    }

    @Override
    public int incrementOrderCount(Long id) {
        return mapper.update(null, Wrappers.<UserEntity>lambdaUpdate()
                .setSql("order_count = order_count + 1")
                .eq(UserEntity::getId, id));
    }

    @Override
    public int decrementOrderCount(Long id) {
        // 用 GREATEST 兜底，补偿多跑一次也不会把计数减成负数
        return mapper.update(null, Wrappers.<UserEntity>lambdaUpdate()
                .setSql("order_count = GREATEST(order_count - 1, 0)")
                .eq(UserEntity::getId, id));
    }
}
