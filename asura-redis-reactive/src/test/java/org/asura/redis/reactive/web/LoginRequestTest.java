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
}
