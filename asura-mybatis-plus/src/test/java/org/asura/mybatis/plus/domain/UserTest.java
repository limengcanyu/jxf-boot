package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.exception.BadRequestException;
import org.asura.mybatis.plus.exception.ConflictException;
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
        // null 与"格式不对"要落到同一个 400，不能靠正则匹配时抛 NPE 变成 500
        assertThatThrownBy(() -> User.register(null, 28, "a@example.com"))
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
        assertThatThrownBy(() -> User.register("alice", 28, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
    }

    /** 1 与 150 是年龄闭区间的两个端点，必须都能注册成功。 */
    @Test
    void ageAcceptsBothEndpoints() {
        assertThat(User.register("alice", 1, "alice@example.com").age()).isEqualTo(1);
        assertThat(User.register("bob", 150, "bob@example.com").age()).isEqualTo(150);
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

    @Test
    void changeProfileRejectsInvalidAgeAndEmail() {
        User user = User.register("alice", 28, "alice@example.com");

        assertThatThrownBy(() -> user.changeProfile(151, "alice@example.com"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("1~150");
        assertThatThrownBy(() -> user.changeProfile(28, ""))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
        assertThat(user.age()).isEqualTo(28);
    }

    @Test
    void enableIsRejectedWhenAlreadyActiveAndWorksWhenDisabled() {
        User user = User.register("alice", 28, "alice@example.com");

        assertThatThrownBy(user::enable)
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已处于正常状态");

        user.disable();
        assertThat(user.status()).isEqualTo(UserStatus.DISABLED);

        user.enable();
        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void requireActivePassesForActiveUser() {
        User user = User.register("alice", 28, "alice@example.com");

        user.requireActive();

        assertThat(user.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void disablingTouchesUpdatedAt() {
        User user = User.register("alice", 28, "alice@example.com");
        var before = user.updatedAt();

        user.disable();

        assertThat(user.updatedAt()).isAfterOrEqualTo(before);
    }

    @Test
    void equalityIsByIdOnly() {
        User first = User.reconstruct(1L, "alice", 28, "alice@example.com", UserStatus.ACTIVE, 0L, null, null);
        User sameId = User.reconstruct(1L, "bob", 30, "bob@example.com", UserStatus.DISABLED, 3L, null, null);
        User otherId = User.reconstruct(2L, "alice", 28, "alice@example.com", UserStatus.ACTIVE, 0L, null, null);

        assertThat(first).isEqualTo(sameId).hasSameHashCodeAs(sameId);
        assertThat(first).isNotEqualTo(otherId).isNotEqualTo(null).isNotEqualTo("alice");
        // hashCode 要跟着 id 变：一律返回常数的话所有用户挤进同一个 HashMap 桶，退化成链表
        assertThat(first).doesNotHaveSameHashCodeAs(otherId);
    }

    @Test
    void reconstructKeepsAllPersistedFields() {
        var created = java.time.LocalDateTime.of(2024, 5, 1, 10, 0);
        var updated = created.plusDays(1);

        User user = User.reconstruct(9L, "alice", 28, "alice@example.com", UserStatus.DISABLED, 7L, created, updated);

        assertThat(user.id()).isEqualTo(9L);
        assertThat(user.version()).isEqualTo(7L);
        assertThat(user.status()).isEqualTo(UserStatus.DISABLED);
        assertThat(user.createdAt()).isEqualTo(created);
        assertThat(user.updatedAt()).isEqualTo(updated);
    }
}
