package org.asura.mybatisplus.druid.dynamic.datasource.service;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.CreateUserCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 当前租户库上的用户操作。业务代码完全看不到"数据源"三个字，切库发生在连接获取那一刻。
 */
@Service
public class TenantUserService {

    private final TenantUserRepository repository;

    public TenantUserService(TenantUserRepository repository) {
        this.repository = repository;
    }

    public List<TenantUser> list() {
        return repository.findAll();
    }

    public TenantUser get(Long id) {
        return repository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    public long count() {
        return repository.count();
    }

    /**
     * 事务的开始点在当前租户库上：Filter 已经把 key 放进上下文，这里拿到的连接就是那个库的。
     * 注意：事务内再 push 另一个 key 不会生效，因为连接在事务开启时已经绑定。
     */
    @Transactional
    public TenantUser create(CreateUserCommand command) {
        String tag = TenantContext.current();
        if (tag == null) {
            throw new IllegalStateException("缺少租户上下文");
        }
        return repository.save(TenantUser.create(command.username(), command.displayName(), tag));
    }
}
