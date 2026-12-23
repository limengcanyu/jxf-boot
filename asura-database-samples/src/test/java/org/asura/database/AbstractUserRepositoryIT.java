package org.asura.database;

import java.util.UUID;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.asura.database.service.UserService;
import org.asura.database.service.dto.CreateUserCommand;
import org.asura.database.testsupport.AbstractDatabaseIT;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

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

    @Autowired
    UserRepository repository;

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

    /**
     * 把 email 改成别人已占用的值：这是"同一份请求、四种实现给出不同答案"的典型场景。
     *
     * <p>只靠数据库唯一索引兜的话，结果由各家的翻译层决定：JDBC/jOOQ 翻成 {@code DuplicateKeyException}
     * （409，但文案是 handler 里通用的"email 已存在"），JPA 翻成父类
     * {@code DataIntegrityViolationException}（handler 判成 400「长度超出或违反约束」）。
     * 同一个业务错误，两个状态码、三种提示；且 {@code DuplicateKeyException} 是数据访问层的异常，
     * 调用方拿不到"哪个值冲突了"。契约定在服务层：改邮箱撞车就是 409 的 {@link ConflictException}，
     * 与 create 同一句话、带具体值。
     */
    @Test
    void updateToEmailTakenByAnotherUserIsConflictAndLeavesRowUntouched() {
        User first = userService.create(new CreateUserCommand("甲", 20, uniqueEmail()));
        User second = userService.create(new CreateUserCommand("乙", 21, uniqueEmail()));

        assertThatThrownBy(() -> userService.update(second.id(), new CreateUserCommand("乙改名", 21, first.email())))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("邮箱");

        assertThat(userService.require(second.id()).email()).isEqualTo(second.email());
        assertThat(userService.require(second.id()).name()).isEqualTo("乙");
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

    /**
     * 插入一条主键已存在的记录必须失败，而不是把原行改掉。
     *
     * <p>这条是四套实现分歧最大的地方：{@code JpaRepository.save()} 只看主键是否为空，主键由应用侧生成
     * （永远非空）→ 一律走 {@code merge}，于是"插入"退化成 UPDATE，原行被静默覆盖还返回成功；
     * JDBC / jOOQ / r2dbc 这时都会抛唯一键冲突。断言里同时钉住"原行没被改"——
     * 只断异常时，某个实现"先覆盖再抛异常"也能骗过去。
     */
    @Test
    void insertWithExistingIdIsRejectedAndLeavesRowUntouched() {
        User created = userService.create(new CreateUserCommand("原本", 20, uniqueEmail()));

        assertThatThrownBy(() -> repository.insert(new User(created.id(), "覆盖", 99, "x" + uniqueEmail())))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(userService.require(created.id()).name()).isEqualTo("原本");
        assertThat(userService.require(created.id()).age()).isEqualTo(20);
    }

    private static String uniqueEmail() {
        return "it-" + UUID.randomUUID() + "@example.com";
    }
}
