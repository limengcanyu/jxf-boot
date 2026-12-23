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
        // null 与空白各来一遍，短路分支才都走到
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession(null, "张三", "10.0.0.1", 1L))
                .withMessageContaining("用户编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession("u1", null, "10.0.0.1", 1L))
                .withMessageContaining("用户名不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserSession("u1", "张三", " ", 1L))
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

    @Test
    void failsLoudlyWhenLoginAtIsNotANumber() {
        // redis-cli 写成 JSON 字符串、别的语言把毫秒戳当字符串：反序列化成功、类型却是 String。
        // 旧实现 ((Number) loginAt) 抛 ClassCastException，不在"数据读不出来"的白名单里，
        // 于是同一个 key 的 GET 是 500、/raw 是 200，脏读计数也不动
        Map<Object, Object> fields = new HashMap<>();
        fields.put("username", "张三");
        fields.put("ip", "10.0.0.1");
        fields.put("loginAt", "123");

        assertThatThrownBy(() -> UserSession.fromHash("u1", fields))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不是数字")
                .hasMessageContaining("String");
    }

    @Test
    void failsLoudlyWhenUsernameOrIpMissing() {
        // 原实现用 String.valueOf(null)，得到字符串 "null" 一路通过校验，
        // 最后表现为"用户名就是 null"，比直接报错难查得多
        Map<Object, Object> noUsername = new HashMap<>();
        noUsername.put("ip", "10.0.0.1");
        noUsername.put("loginAt", 1000L);
        assertThatThrownBy(() -> UserSession.fromHash("u1", noUsername))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺少 username");

        Map<Object, Object> noIp = new HashMap<>();
        noIp.put("username", "张三");
        noIp.put("loginAt", 1000L);
        assertThatThrownBy(() -> UserSession.fromHash("u1", noIp))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺少 ip");
    }
}
