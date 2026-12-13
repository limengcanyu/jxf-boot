package org.asura.mybatisplus.druid.dynamic.datasource.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.CreateUserCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 当前租户库上的用户操作：仓储不感知租户，tenantTag 必须取自当前上下文。
 */
class TenantUserServiceTest {

    private final TenantUserRepository repository = mock(TenantUserRepository.class);
    private final TenantUserService service = new TenantUserService(repository);

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("列表与计数直接透传给仓储")
    void listAndCountDelegate() {
        when(repository.findAll()).thenReturn(List.of(new TenantUser(1L, "alice", "爱丽丝", "tenant_a", Instant.now())));
        when(repository.count()).thenReturn(7L);

        assertThat(service.list()).hasSize(1);
        assertThat(service.count()).isEqualTo(7);
    }

    @Test
    @DisplayName("按 id 查不到时 404")
    void getMissingUserThrowsNotFound() {
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(9L)).isInstanceOf(UserNotFoundException.class);
    }

    @Test
    @DisplayName("查到就原样返回领域对象")
    void getReturnsDomainObject() {
        TenantUser user = new TenantUser(1L, "alice", "爱丽丝", "tenant_a", Instant.now());
        when(repository.findById(1L)).thenReturn(Optional.of(user));

        assertThat(service.get(1L)).isSameAs(user);
    }

    @Test
    @DisplayName("create 的 tenantTag 来自当前上下文，而不是请求参数")
    void createUsesCurrentTenantTag() {
        TenantContext.push("tenant_b");
        when(repository.save(any(TenantUser.class))).thenAnswer(invocation -> {
            TenantUser toSave = invocation.getArgument(0);
            return new TenantUser(5L, toSave.username(), toSave.displayName(), toSave.tenantTag(), toSave.createdAt());
        });

        TenantUser created = service.create(new CreateUserCommand("dave", "戴夫"));

        ArgumentCaptor<TenantUser> saved = ArgumentCaptor.forClass(TenantUser.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().tenantTag()).isEqualTo("tenant_b");
        assertThat(saved.getValue().id()).isNull();
        assertThat(created.id()).isEqualTo(5L);
    }

    @Test
    @DisplayName("没有租户上下文时拒绝写入，避免把数据落到默认库")
    void createWithoutTenantContextFails() {
        assertThatThrownBy(() -> service.create(new CreateUserCommand("alice", "爱丽丝")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("租户上下文");
    }
}
