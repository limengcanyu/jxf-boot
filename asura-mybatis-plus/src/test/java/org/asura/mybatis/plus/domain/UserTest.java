package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.support.exception.BadRequestException;
import org.asura.mybatis.plus.support.exception.ConflictException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用户聚合的规则。
 * <p>
 * 纯单元测试：领域类不依赖 Spring 与数据库，规则一条一用例，跑完不到 0.1 秒。
 * 如果这里的每一条都能在 service 里被绕过，说明校验写错了层。
 */
class UserTest {

    @Test
    void registerStartsActiveWithoutId() {
        User user = User.register("alice", 28, "alice@example.com");

        assertThat(user.id()).isNull();
        assertThat(user.version()).isNull();
        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void usernameMustBeThreeToThirtyTwoCharacters() {
        assertThatThrownBy(() -> User.register("al", 28, "a@example.com"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("3~32");
        assertThatThrownBy(() -> User.register("a b", 28, "a@example.com"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("3~32");
    }

    @Test
    void ageAndEmailAreValidated() {
        assertThatThrownBy(() -> User.register("alice", 0, "a@example.com"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("1~150");
        assertThatThrownBy(() -> User.register("alice", 28, "not-an-email"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
    }

    @Test
    void disablingTwiceIsConflict() {
        User user = User.register("alice", 28, "alice@example.com");

        user.disable();

        assertThatThrownBy(user::disable)
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已处于禁用");
    }

    @Test
    void disabledUserCannotBeUsedAsActive() {
        User user = User.register("alice", 28, "alice@example.com");
        user.disable();

        assertThatThrownBy(user::requireActive)
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("DISABLED（已禁用）");
    }

    @Test
    void changeProfileUpdatesFieldsButKeepsUsername() {
        User user = User.register("alice", 28, "alice@example.com");

        user.changeProfile(29, "alice2@example.com");

        assertThat(user.age()).isEqualTo(29);
        assertThat(user.email()).isEqualTo("alice2@example.com");
        assertThat(user.username()).isEqualTo("alice");
    }
}
