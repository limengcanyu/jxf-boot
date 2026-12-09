package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时把配置里声明的租户库都建表灌种子。
 * <p>
 * 用 dynamic-datasource 时 {@code spring.sql.init} 不会对每个库执行（它只认主数据源），
 * 漏了这一步的第一个症状是 "Table t_user not found"。
 */
@Component
public class TenantBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TenantBootstrap.class);

    private final TenantRegistry registry;

    public TenantBootstrap(TenantRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void run(ApplicationArguments args) {
        registry.initializeSchemas();
        log.info("已初始化租户库：{}", registry.keys());
    }
}
