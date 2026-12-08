package org.asura.ddd.structure.user;

import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.user.domain.exception.UserNotFoundException;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 用户聚合与值对象的校验规则。 */
class UserTest {

    private static final Address ADDRESS = new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000");

    @Test
    void registeredUserIsEnabledWithGeneratedId() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);

        assertThat(user.id()).isNotBlank();
        assertThat(user.enabled()).isTrue();
        assertThat(user.createdAt()).isEqualTo(user.updatedAt());
    }

    @Test
    void invalidUsernameIsRejected() {
        assertThatThrownBy(() -> User.register("al", "a@example.com",
                PhoneNumber.ofChina("13800138000"), ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("3~32");
    }

    @Test
    void invalidEmailIsRejected() {
        assertThatThrownBy(() -> User.register("alice", "not-an-email",
                PhoneNumber.ofChina("13800138000"), ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
    }

    @Test
    void disabledUserCannotPassActiveCheck() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);

        user.disable();

        assertThatThrownBy(user::requireEnabled)
                .isInstanceOf(UserNotFoundException.class)
                .hasMessageContaining("已禁用");
    }

    @Test
    void phoneNumberRequiresDigitsOnly() {
        assertThatThrownBy(() -> PhoneNumber.ofChina("138-0013-8000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("7~15");
    }
}
