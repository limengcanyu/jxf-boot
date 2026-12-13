package org.asura.database.infrastructure.jpa;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
        verify(jpaRepository).save(captor.capture());
        UserEntity saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(1L);
        assertThat(saved.getEmail()).isEqualTo("u1@example.com");
    }

    @Test
    void updateSavesOnlyWhenRowExists() {
        when(jpaRepository.existsById(1L)).thenReturn(true);
        when(jpaRepository.existsById(2L)).thenReturn(false);

        assertThat(repository.update(user(1L))).isEqualTo(1);
        assertThat(repository.update(user(2L))).isZero();
        verify(jpaRepository, never()).save(entity(2L));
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
        return new UserEntity(id, "张三", 30, "u" + id + "@example.com");
    }
}
