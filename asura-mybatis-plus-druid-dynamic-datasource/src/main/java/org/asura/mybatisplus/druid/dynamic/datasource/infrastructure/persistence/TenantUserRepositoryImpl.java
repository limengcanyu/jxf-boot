package org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.converter.TenantUserConverter;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.entity.TenantUserEntity;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.mapper.TenantUserMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 仓储实现不持有任何租户信息：Mapper 拿到的是 {@code DynamicRoutingDataSource} 的代理连接，
 * key 在 {@code TenantContext} 线程变量里，切库对这里完全透明。
 */
@Repository
public class TenantUserRepositoryImpl implements TenantUserRepository {

    private final TenantUserMapper mapper;
    private final TenantUserConverter converter;

    public TenantUserRepositoryImpl(TenantUserMapper mapper, TenantUserConverter converter) {
        this.mapper = mapper;
        this.converter = converter;
    }

    @Override
    public List<TenantUser> findAll() {
        return mapper.selectList(Wrappers.<TenantUserEntity>lambdaQuery()
                        .orderByAsc(TenantUserEntity::getId))
                .stream()
                .map(converter::toDomain)
                .toList();
    }

    @Override
    public Optional<TenantUser> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(converter::toDomain);
    }

    @Override
    public TenantUser save(TenantUser user) {
        TenantUserEntity entity = converter.toEntity(user);
        mapper.insert(entity);
        return converter.toDomain(entity);
    }

    @Override
    public long count() {
        return mapper.selectCount(Wrappers.emptyWrapper());
    }
}
