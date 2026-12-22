package org.asura.security.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户名比较的唯一口径。
 * <p>
 * 这几条不是为了覆盖率，是为了钉住两个真实故障：看自己被 403、管理员绕过自锁把自己禁掉。
 */
class AccountAccessTest {

    private final AccountAccess accountAccess = new AccountAccess();

    @Test
    @DisplayName("完全一致算自己")
    void sameNameIsSelf() {
        assertThat(accountAccess.isSelf("alice", "alice")).isTrue();
    }

    @Test
    @DisplayName("大小写不同仍是同一个人（库里的比较就是这么做的）")
    void caseInsensitive() {
        assertThat(accountAccess.isSelf("ALICE", "alice")).isTrue();
        assertThat(accountAccess.isSelf("Alice", "ALICE")).isTrue();
    }

    @Test
    @DisplayName("不同用户名不是自己")
    void differentNameIsNotSelf() {
        assertThat(accountAccess.isSelf("bob", "alice")).isFalse();
    }

    @Test
    @DisplayName("任一方为 null 都不算自己，避免把匿名请求当成本人")
    void nullIsNeverSelf() {
        assertThat(accountAccess.isSelf(null, "alice")).isFalse();
        assertThat(accountAccess.isSelf("alice", null)).isFalse();
        assertThat(accountAccess.isSelf(null, null)).isFalse();
    }
}
