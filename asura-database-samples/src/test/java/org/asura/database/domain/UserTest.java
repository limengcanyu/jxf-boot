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
    void rejectsNullFields() {
        assertThatThrownBy(() -> new User(1L, null, 30, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("姓名");
        assertThatThrownBy(() -> new User(1L, "张三", null, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("年龄");
        assertThatThrownBy(() -> new User(1L, "张三", 30, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("邮箱");
    }

    @Test
    void acceptsBoundaryValues() {
        // 表结构是 VARCHAR(30) / VARCHAR(120)，年龄区间 0~150：边界值本身必须放行，
        // 拦早了会把「30 个字符的名字」「刚出生的婴儿」「120 字符的邮箱」这些合法数据挡在门外
        assertThat(new User(1L, "a".repeat(30), 0, "a".repeat(108) + "@example.com").name())
                .hasSize(30);
        assertThat(new User(1L, "张三", 150, "z@example.com").age()).isEqualTo(150);
        assertThat(new User(1L, "张三", 30, "a".repeat(108) + "@example.com").email()).hasSize(120);
    }

    @Test
    void rejectsTooLongName() {
        // 表结构是 VARCHAR(30)：31 个字符在 JDBC 侧被翻成 DataIntegrityViolation、在 r2dbc 侧
        // 被翻成 DataAccessResourceFailure（500）。领域层先挡住，四套实现的行为才一致。
        assertThatThrownBy(() -> new User(1L, "a".repeat(31), 30, "z@example.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("30");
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
