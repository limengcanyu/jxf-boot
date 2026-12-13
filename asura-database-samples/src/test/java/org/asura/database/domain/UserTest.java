package org.asura.database.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 领域不变式：四种实现共用同一个 {@code User}，校验只有这一处。
 */
class UserTest {

    @Test
    void acceptsWellFormedUser() {
        assertThat(new User(1L, "张三", 30, "zhang@example.com").name()).isEqualTo("张三");
    }

    @Test
    void rejectsNonPositiveId() {
        assertThatThrownBy(() -> new User(0L, "张三", 30, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ID");
        assertThatThrownBy(() -> new User(null, "张三", 30, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsBlankName() {
        assertThatThrownBy(() -> new User(1L, "  ", 30, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("姓名");
    }

    @Test
    void rejectsOutOfRangeAge() {
        assertThatThrownBy(() -> new User(1L, "张三", -1, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("年龄");
        assertThatThrownBy(() -> new User(1L, "张三", 151, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMalformedEmail() {
        assertThatThrownBy(() -> new User(1L, "张三", 30, "not-an-email"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("邮箱");
    }

    @Test
    void rejectsTooLongEmail() {
        String email = "a".repeat(110) + "@example.com";

        assertThatThrownBy(() -> new User(1L, "张三", 30, email))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("120");
    }
}
