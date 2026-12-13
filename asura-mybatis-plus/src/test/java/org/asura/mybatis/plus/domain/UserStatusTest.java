package org.asura.mybatis.plus.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 状态枚举：库里存的是 name()，所以名字本身也是契约，别随手改名。 */
class UserStatusTest {

    @Test
    void namesAreTheStoredContract() {
        assertThat(UserStatus.ACTIVE.name()).isEqualTo("ACTIVE");
        assertThat(UserStatus.DISABLED.name()).isEqualTo("DISABLED");
    }

    @Test
    void everyValueHasChineseDescription() {
        for (UserStatus status : UserStatus.values()) {
            assertThat(status.description()).isNotBlank();
        }
    }
}