package org.asura.mybatisplus.druid.dynamic.datasource.service;

import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code @DS("platform")} 由 AOP 生效，单测只能验证方法体不依赖上下文。
 */
class PlatformUserServiceTest {

    @Test
    @DisplayName("平台用户服务直接走仓储，不读线程上下文")
    void listReadsFromRepository() {
        TenantUserRepository repository = mock(TenantUserRepository.class);
        when(repository.findAll()).thenReturn(List.of(
                new TenantUser(1L, "admin", "平台管理员", "platform", Instant.now())));

        List<TenantUser> users = new PlatformUserService(repository).list();

        assertThat(users).singleElement().satisfies(user -> {
            assertThat(user.tenantTag()).isEqualTo("platform");
            assertThat(user.username()).isEqualTo("admin");
        });
    }
}
