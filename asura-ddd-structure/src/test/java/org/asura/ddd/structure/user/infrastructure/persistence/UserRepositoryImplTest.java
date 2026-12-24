package org.asura.ddd.structure.user.infrastructure.persistence;

import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户仓储：按 id / 用户名 / 邮箱三种方式取、插入更新分流、乐观锁冲突。
 * <p>
 * 唯一约束的真实行为（并发插入同名）由 {@code UserApiIT} 在 MySQL 上验，这里只验仓储逻辑。
 */
class UserRepositoryImplTest {

    private UserMapper mapper;
    private UserRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        mapper = mock(UserMapper.class);
        repository = new UserRepositoryImpl(mapper);
    }

    @Test
    void findByIdReturnsEmptyWhenMissingAndMapsWhenPresent() {
        when(mapper.selectById("missing")).thenReturn(null);
        assertThat(repository.findById("missing")).isEmpty();

        when(mapper.selectById("u1")).thenReturn(entity(false));
        assertThat(repository.findById("u1")).get().extracting(User::username).isEqualTo("alice");
    }

    @Test
    void findByUsernameAndEmailUseTheSameFirstRowMapping() {
        when(mapper.selectList(any())).thenReturn(List.of(entity(true)));

        assertThat(repository.findByUsername("alice")).get().extracting(User::enabled).isEqualTo(true);
        assertThat(repository.findByEmail("alice@example.com")).get().extracting(User::email)
                .isEqualTo("alice@example.com");
    }

    @Test
    void findByUsernameReturnsEmptyWhenNoRow() {
        when(mapper.selectList(any())).thenReturn(List.of());

        assertThat(repository.findByUsername("nobody")).isEmpty();
    }

    @Test
    void saveInsertsNewUser() {
        when(mapper.selectById("u1")).thenReturn(null);
        User user = user();

        assertThat(repository.save(user)).isSameAs(user);

        org.mockito.ArgumentCaptor<UserEntity> inserted = org.mockito.ArgumentCaptor.forClass(UserEntity.class);
        verify(mapper).insert(inserted.capture());
        assertThat(inserted.getValue().getId()).isEqualTo("u1");
        assertThat(inserted.getValue().getVersion()).isEqualTo(1L);
        assertThat(inserted.getValue().getPhoneCountryCode()).isEqualTo("+86");
    }

    @Test
    void saveUpdatesExistingUser() {
        UserEntity existing = entity(true);
        // 既有行的邮箱与城市故意与内存对象不同：否则「没 copy」也能通过断言
        existing.setEmail("stale@example.com");
        existing.setAddressCity("宁波市");
        when(mapper.selectById("u1")).thenReturn(existing);
        when(mapper.updateById(any(UserEntity.class))).thenReturn(1);

        User user = user();
        assertThat(repository.save(user)).isSameAs(user);

        org.mockito.ArgumentCaptor<UserEntity> updated = org.mockito.ArgumentCaptor.forClass(UserEntity.class);
        verify(mapper).updateById(updated.capture());
        assertThat(updated.getValue().getEmail()).isEqualTo("alice@example.com");
        assertThat(updated.getValue().getAddressCity()).isEqualTo("杭州市");
    }

    @Test
    void saveReportsConflictWhenVersionDoesNotMatch() {
        when(mapper.selectById("u1")).thenReturn(entity(true));
        when(mapper.updateById(any(UserEntity.class))).thenReturn(0);

        assertThatThrownBy(() -> repository.save(user()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("用户已被并发修改");
    }

    private static UserEntity entity(boolean enabled) {
        UserEntity entity = new UserEntity();
        entity.setId("u1");
        entity.setUsername("alice");
        entity.setEmail("alice@example.com");
        entity.setPhoneCountryCode("+86");
        entity.setPhoneNumber("13800138000");
        entity.setAddressProvince("浙江省");
        entity.setAddressCity("杭州市");
        entity.setAddressDistrict("西湖区");
        entity.setAddressDetail("文三路 100 号");
        entity.setAddressZipCode("310000");
        entity.setEnabled(enabled);
        entity.setVersion(1L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private static User user() {
        return User.reconstruct("u1", "alice", "alice@example.com", PhoneNumber.ofChina("13800138000"),
                new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"), true,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
    }
}