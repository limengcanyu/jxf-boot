package org.asura.database.service;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.ReactiveUserRepository;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.util.IdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 响应式服务：重点断言"发的是哪个信号"，而不是先拿到空值再结束。
 */
class ReactiveUserServiceTest {

    private ReactiveUserRepository repository;

    private ReactiveUserService service;

    @BeforeEach
    void setUp() {
        repository = mock(ReactiveUserRepository.class);
        service = new ReactiveUserService(repository, new IdGenerator());
    }

    @Test
    void findAllAndCountPassThrough() {
        when(repository.findAll()).thenReturn(Flux.just(user(1L)));
        when(repository.count()).thenReturn(Mono.just(1L));

        StepVerifier.create(service.findAll().map(User::id)).expectNext(1L).verifyComplete();
        StepVerifier.create(service.count()).expectNext(1L).verifyComplete();
    }

    @Test
    void requireEmitsErrorWhenMissing() {
        when(repository.findById(1L)).thenReturn(Mono.just(user(1L)));
        when(repository.findById(2L)).thenReturn(Mono.empty());

        StepVerifier.create(service.require(1L)).expectNext(user(1L)).verifyComplete();
        StepVerifier.create(service.require(2L)).expectError(ResourceNotFoundException.class).verify();
    }

    @Test
    void createInsertsWhenEmailIsFree() {
        when(repository.findByEmail("new@example.com")).thenReturn(Mono.empty());
        when(repository.insert(any())).thenReturn(Mono.just(1L));

        StepVerifier.create(service.create(new CreateUserCommand("新用户", 20, "new@example.com")))
                .assertNext(created -> {
                    assertThat(created.id()).isGreaterThan(1000L);
                    assertThat(created.email()).isEqualTo("new@example.com");
                })
                .verifyComplete();
    }

    @Test
    void createRejectsDuplicateEmail() {
        when(repository.findByEmail("dup@example.com")).thenReturn(Mono.just(user(1L)));

        StepVerifier.create(service.create(new CreateUserCommand("重复", 20, "dup@example.com")))
                .expectError(ConflictException.class)
                .verify();
        verify(repository, never()).insert(any());
    }

    @Test
    void updateEmitsNotFoundWhenRowMissing() {
        when(repository.findById(9L)).thenReturn(Mono.empty());

        StepVerifier.create(service.update(9L, new CreateUserCommand("X", 20, "x@example.com")))
                .expectError(ResourceNotFoundException.class)
                .verify();
        verify(repository, never()).update(any());
    }

    @Test
    void updateRejectsEmailTakenByAnotherUser() {
        when(repository.findById(2L)).thenReturn(Mono.just(user(2L)));
        when(repository.findByEmail("taken@example.com")).thenReturn(Mono.just(user(1L)));

        StepVerifier.create(service.update(2L, new CreateUserCommand("乙", 21, "taken@example.com")))
                .expectError(ConflictException.class)
                .verify();
        verify(repository, never()).update(any());
    }

    @Test
    void updateAllowsKeepingOwnEmail() {
        User changed = new User(1L, "改名", 31, "u@example.com");
        when(repository.findById(1L)).thenReturn(Mono.just(user(1L)), Mono.just(changed));
        when(repository.findByEmail("u@example.com")).thenReturn(Mono.just(user(1L)));
        when(repository.update(any())).thenReturn(Mono.just(1L));

        StepVerifier.create(service.update(1L, new CreateUserCommand("改名", 31, "u@example.com")))
                .expectNext(changed)
                .verifyComplete();
    }

    @Test
    void updateEmitsNotFoundWhenNothingUpdated() {
        when(repository.findById(1L)).thenReturn(Mono.just(user(1L)));
        when(repository.findByEmail("u@example.com")).thenReturn(Mono.empty());
        when(repository.update(any())).thenReturn(Mono.just(0L));

        StepVerifier.create(service.update(1L, new CreateUserCommand("改名", 31, "u@example.com")))
                .expectError(ResourceNotFoundException.class)
                .verify();
    }

    @Test
    void updateReloadsRowAfterWrite() {
        User changed = new User(1L, "改名", 31, "u@example.com");
        when(repository.findById(1L)).thenReturn(Mono.just(user(1L)), Mono.just(changed));
        when(repository.findByEmail("u@example.com")).thenReturn(Mono.empty());
        when(repository.update(any())).thenReturn(Mono.just(1L));

        StepVerifier.create(service.update(1L, new CreateUserCommand("改名", 31, "u@example.com")))
                .expectNext(changed)
                .verifyComplete();
    }

    @Test
    void deleteEmitsNotFoundWhenNothingDeleted() {
        when(repository.deleteById(9L)).thenReturn(Mono.just(0L));

        StepVerifier.create(service.delete(9L)).expectError(ResourceNotFoundException.class).verify();
    }

    @Test
    void deleteCompletesWhenRowDeleted() {
        when(repository.deleteById(1L)).thenReturn(Mono.just(1L));

        StepVerifier.create(service.delete(1L)).verifyComplete();
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
