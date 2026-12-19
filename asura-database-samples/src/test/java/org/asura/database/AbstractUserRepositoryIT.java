package org.asura.database;

import java.util.UUID;

import org.asura.database.domain.User;
import org.asura.database.service.UserService;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.testsupport.AbstractDatabaseIT;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 阻塞式三套实现（JdbcClient / JPA / jOOQ）共用的行为契约。
 *
 * <p>同一组用例在三个 profile 下各跑一遍：只要某一套实现的行为跑偏，对应的子类就会红。
 * 这是"四种写法到底有没有差异"最直接的证据——接口相同就一直绿，接口相同但行为不同就会红。
 * 三个子类各自用自己的 MySQL database（见 {@link AbstractDatabaseIT}），互不删表。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
abstract class AbstractUserRepositoryIT extends AbstractDatabaseIT {

    @Autowired
    UserService userService;

    @Test
    void seededRowsAreVisible() {
        assertThat(userService.findAll()).extracting(User::id).contains(1L, 2L, 3L);
        assertThat(userService.count()).isGreaterThanOrEqualTo(3L);
    }

    @Test
    void createThenReadThenDelete() {
        String email = uniqueEmail();
        User created = userService.create(new CreateUserCommand("韩梅", 25, email));

        assertThat(created.id()).isGreaterThan(1000L);
        assertThat(userService.require(created.id()).email()).isEqualTo(email);

        userService.delete(created.id());

        assertThatThrownBy(() -> userService.require(created.id()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateRewritesFields() {
        User created = userService.create(new CreateUserCommand("原名", 20, uniqueEmail()));

        User updated = userService.update(created.id(), new CreateUserCommand("新名", 33, created.email()));

        assertThat(updated.name()).isEqualTo("新名");
        assertThat(updated.age()).isEqualTo(33);
    }

    @Test
    void duplicateEmailIsRejected() {
        User created = userService.create(new CreateUserCommand("张一", 21, uniqueEmail()));

        assertThatThrownBy(() -> userService.create(new CreateUserCommand("张二", 22, created.email())))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("邮箱");
    }

    @Test
    void missingRowsAreNotFound() {
        assertThatThrownBy(() -> userService.require(999_999L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> userService.update(999_999L, new CreateUserCommand("X", 1, uniqueEmail())))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> userService.delete(999_999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static String uniqueEmail() {
        return "it-" + UUID.randomUUID() + "@example.com";
    }
}
