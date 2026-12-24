package org.asura.ddd.structure.user;

import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;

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
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已禁用");
    }

    @Test
    void phoneNumberRequiresDigitsOnly() {
        assertThatThrownBy(() -> PhoneNumber.ofChina("138-0013-8000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("7~15");
    }

    @Test
    void updateProfileChangesContactDataAndKeepsUsername() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);

        user.updateProfile("alice2@example.com", PhoneNumber.ofChina("13900139000"),
                new Address("江苏省", "南京市", "鼓楼区", "中山路 8 号", "210000"));

        assertThat(user.email()).isEqualTo("alice2@example.com");
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.phoneNumber().number()).isEqualTo("13900139000");
        assertThat(user.updatedAt()).isAfterOrEqualTo(user.createdAt());
    }

    @Test
    void updateProfileRejectsBadEmailAndMissingFields() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);

        assertThatThrownBy(() -> user.updateProfile("not-an-email",
                PhoneNumber.ofChina("13900139000"), ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
        assertThatThrownBy(() -> user.updateProfile("alice@example.com", null, ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址不能为空");
        assertThatThrownBy(() -> User.register("alice", "alice@example.com",
                null, ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址不能为空");
    }

    @Test
    void disabledUserCanBeEnabledAgain() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);
        user.disable();

        user.enable();

        assertThat(user.enabled()).isTrue();
        user.requireEnabled();
    }

    @Test
    void valueObjectsValidateTheirInput() {
        assertThatThrownBy(() -> new PhoneNumber("86", "13800138000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("区号格式不正确");
        assertThatThrownBy(() -> new Address(" ", "杭州市", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("省份不能为空");
        assertThatThrownBy(() -> new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", "3100"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮编应为 6 位数字");

        assertThat(PhoneNumber.ofChina("13800138000").toString()).isEqualTo("+8613800138000");
        assertThat(ADDRESS.toString()).isEqualTo("浙江省杭州市西湖区文三路 100 号");
    }

    @Test
    void addressRejectsEveryBlankPart() {
        // 四个文本字段各有一次校验：只测省份的话，把城市/区县/详情的校验删掉也照样绿
        assertThatThrownBy(() -> new Address("浙江省", " ", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("城市不能为空");
        assertThatThrownBy(() -> new Address("浙江省", "杭州市", " ", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("区县不能为空");
        assertThatThrownBy(() -> new Address("浙江省", "杭州市", "西湖区", " ", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("详细地址不能为空");
    }

    @Test
    void registerRejectsNullUsernamePhoneOrAddress() {
        assertThatThrownBy(() -> User.register(null, "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("用户名");
        assertThatThrownBy(() -> User.register("alice", "alice@example.com", null, ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址");
        assertThatThrownBy(() -> User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址");
        assertThatThrownBy(() -> User.register("alice", null, PhoneNumber.ofChina("13800138000"), ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮箱格式");
    }

    @Test
    void updateProfileRejectsNullPhoneOrAddress() {
        User user = User.register("alice", "alice@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS);

        assertThatThrownBy(() -> user.updateProfile("alice@example.com", null, ADDRESS))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址");
        assertThatThrownBy(() -> user.updateProfile("alice@example.com", PhoneNumber.ofChina("13800138000"), null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("手机号与地址");
    }

    @Test
    void valueObjectsRejectNullInputs() {
        assertThatThrownBy(() -> new PhoneNumber(null, "13800138000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("区号");
        assertThatThrownBy(() -> new PhoneNumber("+86", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("电话号码");
        assertThatThrownBy(() -> new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("邮编");
        assertThatThrownBy(() -> new Address(null, "杭州市", "西湖区", "文三路 100 号", "310000"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("省份不能为空");
    }

    @Test
    void reconstructKeepsStoredState() {
        Instant created = Instant.parse("2026-01-01T00:00:00Z");
        User user = User.reconstruct("u1", "alice", "alice@example.com",
                PhoneNumber.ofChina("13800138000"), ADDRESS, false, created, created);

        assertThat(user.id()).isEqualTo("u1");
        assertThat(user.enabled()).isFalse();
        assertThat(user.createdAt()).isEqualTo(created);
        assertThatThrownBy(user::requireEnabled).isInstanceOf(ConflictException.class);
    }
}