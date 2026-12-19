package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.asura.redis.reactive.web.dto.LoginRequest;
import org.junit.jupiter.api.Test;

class LoginRequestTest {

    @Test
    void acceptsCompletePayload() {
        LoginRequest request = new LoginRequest("u1", "张三", "10.0.0.1");

        assertThat(request.userId()).isEqualTo("u1");
    }

    @Test
    void rejectsEachMissingField() {
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest(null, "张三", "10.0.0.1"))
                .withMessageContaining("userId");
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest("u1", " ", "10.0.0.1"))
                .withMessageContaining("username");
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest("u1", "张三", ""))
                .withMessageContaining("ip");
    }

    @Test
    void rejectsEachBlankOrNullFieldOnEveryOperand() {
        // null 与全空白要各测一遍：`a == null || a.isBlank()` 短路之后第二个操作数才被执行，
        // 只测 null 的分支覆盖永远是 50%
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest(" ", "张三", "10.0.0.1"))
                .withMessageContaining("userId");
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest("u1", null, "10.0.0.1"))
                .withMessageContaining("username");
        assertThatIllegalArgumentException().isThrownBy(() -> new LoginRequest("u1", "张三", null))
                .withMessageContaining("ip");
    }
}
