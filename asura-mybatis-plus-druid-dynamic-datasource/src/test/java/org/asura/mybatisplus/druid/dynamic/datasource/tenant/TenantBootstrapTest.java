package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动时把配置里声明的库都建表：漏这一步的第一个症状就是 "Table 't_user' doesn't exist"。
 */
class TenantBootstrapTest {

    @Test
    @DisplayName("run 一次会把所有已注册的库交给 registry 初始化")
    void initializesEveryRegisteredDatabase() {
        TenantRegistry registry = mock(TenantRegistry.class);
        when(registry.keys()).thenReturn(List.of("platform", "tenant_a"));

        new TenantBootstrap(registry).run(null);

        verify(registry).initializeSchemas();
    }
}
