package org.asura.mybatisplus.druid.dynamic.datasource.service;

import com.baomidou.dynamic.datasource.annotation.DS;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 固定读平台库，不受请求头影响。
 * <p>
 * {@code @DS} 通过 AOP 在方法执行前 push 平台库、执行后 poll，因此优先级高于 Filter 设的上下文。
 * 这也意味着它只能加在**被代理调用**的方法上：同一个类里 this.method() 调不到代理，注解会失效。
 */
@Service
@DS("platform")
public class PlatformUserService {

    private final TenantUserRepository repository;

    public PlatformUserService(TenantUserRepository repository) {
        this.repository = repository;
    }

    public List<TenantUser> list() {
        return repository.findAll();
    }
}
