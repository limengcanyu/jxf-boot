package org.asura.redis.reactive.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UserSessionTest {

    @Test
    void rejectsBlankFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession(" ", "张三", "10.0.0.1", 1L))
                .withMessageContaining("用户编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession("u1", "", "10.0.0.1", 1L))
                .withMessageContaining("用户名不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession("u1", "张三", null, 1L))
                .withMessageContaining("登录 IP 不能为空");
    }

    @Test
    void rejectsNonPositiveLoginTime() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession("u1", "张三", "10.0.0.1", 0L))
                .withMessageContaining("登录时间必须是正数毫秒戳");
    }

    @Test
    void flattensToHashFields() {
        UserSession session = new UserSession("u1", "张三", "10.0.0.1", 1796816469114L);

        assertThat(session.toHash())
                .containsEntry("username", "张三")
                .containsEntry("ip", "10.0.0.1")
                .containsEntry("loginAt", 1796816469114L)
                .hasSize(3);
    }

    @Test
    void roundTripsThroughHash() {
        UserSession original = new UserSession("u1", "张三", "10.0.0.1", 1796816469114L);

        UserSession restored = UserSession.fromHash("u1", new HashMap<>(original.toHash()));

        assertThat(restored).isEqualTo(original);
    }

    @Test
    void toleratesIntegerLoginAtFromJackson() {
        // JSON 反序列化回来的小整数可能是 Integer 而不是 Long，直接 (Long) 强转会 ClassCastException
        Map<Object, Object> fields = new HashMap<>();
        fields.put("username", "张三");
        fields.put("ip", "10.0.0.1");
        fields.put("loginAt", 1000);

        assertThat(UserSession.fromHash("u1", fields).loginAtEpochMilli()).isEqualTo(1000L);
    }

    @Test
    void failsLoudlyWhenLoginAtMissing() {
        Map<Object, Object> fields = new HashMap<>();
        fields.put("username", "张三");

        assertThatThrownBy(() -> UserSession.fromHash("u1", fields))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺少 loginAt");
    }
}
