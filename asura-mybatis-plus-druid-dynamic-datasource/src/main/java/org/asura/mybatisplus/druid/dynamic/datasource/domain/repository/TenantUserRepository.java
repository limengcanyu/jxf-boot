package org.asura.mybatisplus.druid.dynamic.datasource.domain.repository;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;

import java.util.List;
import java.util.Optional;

/**
 * 租户用户仓储。所有方法都落在"当前上下文指向的那个库"上，仓储本身不感知租户。
 */
public interface TenantUserRepository {

    List<TenantUser> findAll();

    Optional<TenantUser> findById(Long id);

    TenantUser save(TenantUser user);

    long count();
}
