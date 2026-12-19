package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserTest {

    @Test
    void withOrderCountOnlyChangesCount() {
        User user = new User(1L, "alice", "爱丽丝", 2, Instant.EPOCH);

        User bumped = user.withOrderCount(3);

        assertThat(bumped.orderCount()).isEqualTo(3);
        assertThat(bumped.username()).isEqualTo("alice");
        assertThat(bumped.createdAt()).isEqualTo(Instant.EPOCH);
    }

    @Test
    void rejectsBlankUsername() {
        assertThatThrownBy(() -> new User(1L, "", "爱丽丝", 0, Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("username");
    }

    @Test
    void rejectsNullUsername() {
        // 全空白与 null 是两条不同的分支：只判 null 会把 " " 放进来，只判 isBlank 会 NPE
        assertThatThrownBy(() -> new User(1L, null, "爱丽丝", 0, Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("username");
    }

    @Test
    void rejectsNegativeOrderCount() {
        assertThatThrownBy(() -> new User(1L, "alice", "爱丽丝", -1, Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderCount");
    }
}
