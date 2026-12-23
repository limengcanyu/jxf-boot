package org.asura.database.service;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.util.IdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 阻塞式服务的编排逻辑：查重、404 翻译、写影响行数的判定。
 */
class UserServiceTest {

    private UserRepository repository;

    private UserService service;

    @BeforeEach
    void setUp() {
        repository = mock(UserRepository.class);
        service = new UserService(repository, new IdGenerator());
    }

    @Test
    void findAllAndCountPassThrough() {
        when(repository.findAll()).thenReturn(List.of(user(1L)));
        when(repository.count()).thenReturn(1L);

        assertThat(service.findAll()).hasSize(1);
        assertThat(service.count()).isEqualTo(1L);
    }

    @Test
    void requireReturnsRowOrThrows() {
        when(repository.findById(1L)).thenReturn(Optional.of(user(1L)));
        when(repository.findById(2L)).thenReturn(Optional.empty());

        assertThat(service.require(1L).id()).isEqualTo(1L);
        assertThatThrownBy(() -> service.require(2L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("2");
    }

    @Test
    void createInsertsWhenEmailIsFree() {
        when(repository.findByEmail("new@example.com")).thenReturn(Optional.empty());
        when(repository.insert(any())).thenReturn(1);

        User created = service.create(new CreateUserCommand("新用户", 20, "new@example.com"));

        assertThat(created.id()).isGreaterThan(1000L);
        assertThat(created.email()).isEqualTo("new@example.com");
        verify(repository).insert(created);
    }

    @Test
    void createRejectsDuplicateEmailBeforeInsert() {
        when(repository.findByEmail("dup@example.com")).thenReturn(Optional.of(user(1L)));

        assertThatThrownBy(() -> service.create(new CreateUserCommand("重复", 20, "dup@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("邮箱已存在");
        verify(repository, never()).insert(any());
    }

    @Test
    void updateRequiresExistingRowThenReadsBack() {
        User changed = new User(1L, "改名", 31, "u@example.com");
        when(repository.findById(1L)).thenReturn(Optional.of(user(1L)), Optional.of(changed));
        when(repository.update(any())).thenReturn(1);

        User updated = service.update(1L, new CreateUserCommand("改名", 31, "u@example.com"));

        assertThat(updated).isEqualTo(changed);
        verify(repository).update(changed);
    }

    @Test
    void updateRejectsEmailTakenByAnotherUserBeforeWrite() {
        when(repository.findById(2L)).thenReturn(Optional.of(user(2L)));
        when(repository.findByEmail("taken@example.com")).thenReturn(Optional.of(user(1L)));

        assertThatThrownBy(() -> service.update(2L, new CreateUserCommand("乙", 21, "taken@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("邮箱已存在");
        verify(repository, never()).update(any());
    }

    /** 改自己的其它字段时邮箱不变，不能把自己判成冲突。 */
    @Test
    void updateAllowsKeepingOwnEmail() {
        User changed = new User(1L, "改名", 31, "u@example.com");
        when(repository.findById(1L)).thenReturn(Optional.of(user(1L)), Optional.of(changed));
        when(repository.findByEmail("u@example.com")).thenReturn(Optional.of(user(1L)));
        when(repository.update(any())).thenReturn(1);

        assertThat(service.update(1L, new CreateUserCommand("改名", 31, "u@example.com"))).isEqualTo(changed);
    }

    @Test
    void updateMissingRowIs404BeforeWrite() {
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(9L, new CreateUserCommand("X", 20, "x@example.com")))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(repository, never()).update(any());
    }

    @Test
    void updateThatTouchesNothingIs404() {
        when(repository.findById(1L)).thenReturn(Optional.of(user(1L)));
        when(repository.update(any())).thenReturn(0);

        assertThatThrownBy(() -> service.update(1L, new CreateUserCommand("改名", 31, "u@example.com")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteMissingRowIs404() {
        when(repository.deleteById(9L)).thenReturn(0);

        assertThatThrownBy(() -> service.delete(9L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("9");
    }

    @Test
    void deleteExistingRowDoesNotThrow() {
        when(repository.deleteById(1L)).thenReturn(1);

        service.delete(1L);

        verify(repository).deleteById(1L);
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
