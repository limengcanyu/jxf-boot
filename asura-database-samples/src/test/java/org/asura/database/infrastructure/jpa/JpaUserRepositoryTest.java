package org.asura.database.infrastructure.jpa;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaUserRepositoryTest {

    private UserJpaRepository jpaRepository;

    private JpaUserRepository repository;

    @BeforeEach
    void setUp() {
        jpaRepository = mock(UserJpaRepository.class);
        repository = new JpaUserRepository(jpaRepository);
    }

    @Test
    void findAllSortsByIdAndMapsToDomain() {
        when(jpaRepository.findAll(Sort.by("id"))).thenReturn(List.of(entity(1L)));

        assertThat(repository.findAll()).extracting(User::id).containsExactly(1L);
    }

    @Test
    void findByIdAndByEmailMapEmptyToEmpty() {
        when(jpaRepository.findById(1L)).thenReturn(Optional.of(entity(1L)));
        when(jpaRepository.findById(2L)).thenReturn(Optional.empty());
        when(jpaRepository.findByEmail("u1@example.com")).thenReturn(Optional.of(entity(1L)));
        when(jpaRepository.findByEmail("none@example.com")).thenReturn(Optional.empty());

        assertThat(repository.findById(1L)).contains(user(1L));
        assertThat(repository.findById(2L)).isEmpty();
        assertThat(repository.findByEmail("u1@example.com")).contains(user(1L));
        assertThat(repository.findByEmail("none@example.com")).isEmpty();
    }

    @Test
    void insertSavesAndReturnsOne() {
        assertThat(repository.insert(user(1L))).isEqualTo(1);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(jpaRepository).saveAndFlush(captor.capture());
        UserEntity saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(1L);
        assertThat(saved.getEmail()).isEqualTo("u1@example.com");
        // 关键：必须标记为"新增"。save() 只看主键是否为空，主键非空就走 merge，
        // 主键重复时会静默 UPDATE 掉别人的行；isNew=true 才走 persist，冲突由数据库抛。
        assertThat(saved.isNew()).isTrue();
    }

    /**
     * Hibernate 把约束违反一律报成父类 {@code DataIntegrityViolationException}，
     * 而 handler 对父类是 400、对子类是 409。主键/邮箱重复必须被细分出来，
     * 否则同一个冲突在 JPA profile 下回 400「字段值不合法」，在另外三套下回 409「已存在」。
     */
    @Test
    void duplicateKeyViolationBecomesDuplicateKeyException() {
        when(jpaRepository.saveAndFlush(any(UserEntity.class))).thenThrow(new DataIntegrityViolationException(
                "could not execute statement",
                new SQLIntegrityConstraintViolationException("Duplicate entry '1001' for key 'PRIMARY'", "23000", 1062)));

        assertThatThrownBy(() -> repository.insert(user(1L)))
                .isInstanceOf(DuplicateKeyException.class);
    }

    /**
     * 反过来：字段超长（22001）不能被当成"已存在"。这条钉的是 README 第 4 条那个坑——
     * 31 个字符的姓名被告知"email 已存在"，调用方照着提示永远改不对。
     */
    @Test
    void otherIntegrityViolationStaysDataIntegrityViolation() {
        DataIntegrityViolationException tooLong = new DataIntegrityViolationException(
                "could not execute statement", new SQLException("Data too long for column 'name'", "22001", 1406));
        when(jpaRepository.saveAndFlush(any(UserEntity.class))).thenThrow(tooLong);

        assertThatThrownBy(() -> repository.insert(user(1L)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(DuplicateKeyException.class)
                .isSameAs(tooLong);
    }

    /**
     * 成因不是 SQL 异常时也不能瞎猜成"已存在"。这条同时把 {@code instanceof} 的否定分支走到。
     */
    @Test
    void nonSqlCauseStaysDataIntegrityViolation() {
        DataIntegrityViolationException unknown = new DataIntegrityViolationException(
                "boom", new IllegalStateException("no sql cause"));
        when(jpaRepository.saveAndFlush(any(UserEntity.class))).thenThrow(unknown);

        assertThatThrownBy(() -> repository.insert(user(1L)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(DuplicateKeyException.class)
                .isSameAs(unknown);
    }

    @Test
    void updateSavesOnlyWhenRowExists() {
        when(jpaRepository.existsById(1L)).thenReturn(true);
        when(jpaRepository.existsById(2L)).thenReturn(false);

        assertThat(repository.update(user(1L))).isEqualTo(1);
        assertThat(repository.update(user(2L))).isZero();

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(jpaRepository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().isNew()).isFalse();
        verify(jpaRepository, never()).saveAndFlush(argThat(entity -> entity.getId().equals(2L)));
    }

    /** 并发改成同一个邮箱时，update 这条路径也要把 1062 细分出来，否则只有 JPA 回 400。 */
    @Test
    void updateTranslatesDuplicateKeyToo() {
        when(jpaRepository.existsById(1L)).thenReturn(true);
        when(jpaRepository.saveAndFlush(any(UserEntity.class))).thenThrow(new DataIntegrityViolationException(
                "could not execute statement",
                new SQLIntegrityConstraintViolationException("Duplicate entry 'x' for key 'uk_sys_user_email'",
                        "23000", 1062)));

        assertThatThrownBy(() -> repository.update(user(1L))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void updateKeepsOtherIntegrityViolation() {
        DataIntegrityViolationException tooLong = new DataIntegrityViolationException(
                "could not execute statement", new SQLException("Data too long for column 'name'", "22001", 1406));
        when(jpaRepository.existsById(1L)).thenReturn(true);
        when(jpaRepository.saveAndFlush(any(UserEntity.class))).thenThrow(tooLong);

        assertThatThrownBy(() -> repository.update(user(1L)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(DuplicateKeyException.class)
                .isSameAs(tooLong);
    }

    @Test
    void deleteOnlyWhenRowExists() {
        when(jpaRepository.existsById(1L)).thenReturn(true);
        when(jpaRepository.existsById(2L)).thenReturn(false);

        assertThat(repository.deleteById(1L)).isEqualTo(1);
        assertThat(repository.deleteById(2L)).isZero();
        verify(jpaRepository).deleteById(1L);
        verify(jpaRepository, never()).deleteById(2L);
    }

    @Test
    void countDelegates() {
        when(jpaRepository.count()).thenReturn(4L);

        assertThat(repository.count()).isEqualTo(4L);
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }

    private static UserEntity entity(Long id) {
        return new UserEntity(id, "张三", 30, "u" + id + "@example.com", false);
    }
}
