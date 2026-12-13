package org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence;

import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.converter.TenantUserConverter;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.entity.TenantUserEntity;
import org.asura.mybatisplus.druid.dynamic.datasource.infrastructure.persistence.mapper.TenantUserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 仓储实现不持有租户信息：Mapper 拿到的连接由路由数据源决定，这里只验证转换与调用。
 */
class TenantUserRepositoryImplTest {

    private final TenantUserMapper mapper = mock(TenantUserMapper.class);
    private final TenantUserRepositoryImpl repository = new TenantUserRepositoryImpl(mapper, new TenantUserConverter());

    private static TenantUserEntity entity(long id, String username) {
        TenantUserEntity entity = new TenantUserEntity();
        entity.setId(id);
        entity.setUsername(username);
        entity.setDisplayName(username + " 的名字");
        entity.setTenantTag("tenant_a");
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    @Test
    @DisplayName("findAll 按 id 升序取列表并转成领域对象")
    void findAllMapsEntities() {
        when(mapper.selectList(any())).thenReturn(List.of(entity(1L, "alice"), entity(2L, "bob")));

        List<TenantUser> users = repository.findAll();

        assertThat(users).extracting(TenantUser::username).containsExactly("alice", "bob");
        assertThat(users.get(0).tenantTag()).isEqualTo("tenant_a");
    }

    @Test
    @DisplayName("findById 命中与未命中")
    void findByIdHandlesHitAndMiss() {
        when(mapper.selectById(1L)).thenReturn(entity(1L, "alice"));
        when(mapper.selectById(2L)).thenReturn(null);

        assertThat(repository.findById(1L)).get().extracting(TenantUser::username).isEqualTo("alice");
        assertThat(repository.findById(2L)).isEmpty();
    }

    @Test
    @DisplayName("save 插入后把自增 id 写回领域对象")
    void saveReturnsDomainWithGeneratedId() {
        when(mapper.insert(any(TenantUserEntity.class))).thenAnswer(invocation -> {
            invocation.<TenantUserEntity>getArgument(0).setId(7L);
            return 1;
        });

        TenantUser saved = repository.save(TenantUser.create("carol", "卡罗尔", "tenant_a"));

        ArgumentCaptor<TenantUserEntity> captor = ArgumentCaptor.forClass(TenantUserEntity.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getTenantTag()).isEqualTo("tenant_a");
        assertThat(saved.id()).isEqualTo(7L);
        assertThat(saved.username()).isEqualTo("carol");
    }

    @Test
    @DisplayName("count 透传 selectCount")
    void countUsesSelectCount() {
        when(mapper.selectCount(any())).thenReturn(4L);

        assertThat(repository.count()).isEqualTo(4);
    }
}
