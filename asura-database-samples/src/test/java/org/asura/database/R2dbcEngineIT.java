package org.asura.database;

import java.util.UUID;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.ReactiveUserRepository;
import org.asura.database.service.ReactiveUserService;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.testsupport.AbstractDatabaseIT;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import reactor.test.StepVerifier;

/**
 * R2DBC 实现：用 {@code StepVerifier} 断言信号序列，而不是 {@code block()} 后断言值。
 *
 * <p>响应式测试的重点在"什么时候发信号"：404 必须是 {@code onError(ResourceNotFoundException)}，
 * 而不是先发一个空值再结束。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("r2dbc")
class R2dbcEngineIT extends AbstractDatabaseIT {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registerR2dbc(registry, "it_r2dbc");
    }

    @Autowired
    ReactiveUserService userService;

    @Autowired
    ReactiveUserRepository repository;

    @Autowired
    DatabaseClient databaseClient;

    /**
     * 响应式用例无法靠 {@code @Transactional} 回滚（块内信号是异步的），所以在每个用例前清掉
     * 用例自己造的数据，只留 {@code data.sql} 的 1~3 三条种子，保证断言里"总数"是确定的。
     */
    @BeforeEach
    void resetRows() {
        databaseClient.sql("DELETE FROM sys_user WHERE id >= 1000").then().block();
    }

    private static String uniqueEmail() {
        return "it-r2dbc-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void seededRowsAreVisible() {
        StepVerifier.create(userService.findAll().map(User::id))
                .expectNext(1L, 2L, 3L)
                .verifyComplete();

        StepVerifier.create(userService.count())
                .expectNextMatches(count -> count >= 3L)
                .verifyComplete();
    }

    @Test
    void createThenReadThenDelete() {
        String email = "it-r2dbc-" + UUID.randomUUID() + "@example.com";

        StepVerifier.create(userService.create(new CreateUserCommand("韩梅", 25, email)))
                .assertNext(created -> {
                    org.assertj.core.api.Assertions.assertThat(created.id()).isGreaterThan(1000L);
                    org.assertj.core.api.Assertions.assertThat(created.name()).isEqualTo("韩梅");
                    org.assertj.core.api.Assertions.assertThat(created.email()).isEqualTo(email);
                })
                .verifyComplete();

        long createdId = userService.findAll()
                .filter(user -> email.equals(user.email()))
                .map(User::id)
                .blockFirst();

        StepVerifier.create(userService.require(createdId))
                .assertNext(found -> org.assertj.core.api.Assertions.assertThat(found.email()).isEqualTo(email))
                .verifyComplete();

        StepVerifier.create(userService.delete(createdId))
                .verifyComplete();

        StepVerifier.create(userService.require(createdId))
                .expectError(ResourceNotFoundException.class)
                .verify();
    }

    @Test
    void updateRewritesFields() {
        String email = "it-upd-" + UUID.randomUUID() + "@example.com";
        User created = userService.create(new CreateUserCommand("原名字", 20, email)).block();

        StepVerifier.create(userService.update(created.id(), new CreateUserCommand("新名字", 21, email)))
                .assertNext(updated -> {
                    org.assertj.core.api.Assertions.assertThat(updated.id()).isEqualTo(created.id());
                    org.assertj.core.api.Assertions.assertThat(updated.name()).isEqualTo("新名字");
                    org.assertj.core.api.Assertions.assertThat(updated.age()).isEqualTo(21);
                })
                .verifyComplete();

        StepVerifier.create(userService.update(999_999L, new CreateUserCommand("无人", 20, "nobody@example.com")))
                .expectError(ResourceNotFoundException.class)
                .verify();
    }

    @Test
    void duplicateEmailFailsWithConflict() {
        String email = "it-dup-" + UUID.randomUUID() + "@example.com";
        userService.create(new CreateUserCommand("张一", 21, email)).block();

        StepVerifier.create(userService.create(new CreateUserCommand("张二", 22, email)))
                .expectError(ConflictException.class)
                .verify();
    }

    /**
     * 与阻塞侧同一个契约：主键重复必须抛 {@code DuplicateKeyException}，而不是覆盖已有行。
     * 响应式驱动的异常翻译走 {@code R2dbcDialect}，与 JDBC/JPA 不是同一段代码——所以四套实现要各测一遍。
     */
    @Test
    void insertWithExistingIdFailsWithDuplicateKey() {
        User created = userService.create(new CreateUserCommand("原本", 20, uniqueEmail())).block();

        StepVerifier.create(repository.insert(new User(created.id(), "覆盖", 99, "x" + uniqueEmail())))
                .expectError(DuplicateKeyException.class)
                .verify();

        StepVerifier.create(userService.require(created.id()))
                .assertNext(found -> {
                    org.assertj.core.api.Assertions.assertThat(found.name()).isEqualTo("原本");
                    org.assertj.core.api.Assertions.assertThat(found.age()).isEqualTo(20);
                })
                .verifyComplete();
    }

    /**
     * 阻塞侧契约的响应式版本：改邮箱撞车必须是 409 的 {@code ConflictException}。
     *
     * <p>响应式侧状态码本来是对的（r2dbc-mysql 把 1062 翻成 {@code DuplicateKeyException}），
     * 但那是驱动翻译层给出的结果、文案与 create 不一致。断言成业务异常，保证四套实现给的是
     * 同一条契约，而不是同一个巧合。
     */
    @Test
    void updateToTakenEmailFailsWithConflict() {
        String firstEmail = uniqueEmail();
        userService.create(new CreateUserCommand("甲", 20, firstEmail)).block();
        User second = userService.create(new CreateUserCommand("乙", 21, uniqueEmail())).block();

        StepVerifier.create(userService.update(second.id(), new CreateUserCommand("乙改名", 21, firstEmail)))
                .expectError(ConflictException.class)
                .verify();

        StepVerifier.create(userService.require(second.id()))
                .assertNext(found -> {
                    org.assertj.core.api.Assertions.assertThat(found.email()).isEqualTo(second.email());
                    org.assertj.core.api.Assertions.assertThat(found.name()).isEqualTo("乙");
                })
                .verifyComplete();
    }

    @Test
    void missingRowFailsWithNotFound() {
        StepVerifier.create(userService.require(999_999L))
                .expectError(ResourceNotFoundException.class)
                .verify();
        StepVerifier.create(userService.delete(999_999L))
                .expectError(ResourceNotFoundException.class)
                .verify();
    }
}
