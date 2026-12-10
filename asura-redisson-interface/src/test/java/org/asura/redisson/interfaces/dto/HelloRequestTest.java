package org.asura.redisson.interfaces.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 契约参数的自校验。
 *
 * <p>这些校验在客户端构造时就跑，所以能在请求发出去之前拦住明显错误的入参；
 * 服务端反序列化时同样会执行一遍——两端的判断因此不可能不一致，这正是把校验放在 DTO 里的理由。</p>
 */
class HelloRequestTest {

    @Test
    void defaultsToSingleRepeat() {
        HelloRequest request = HelloRequest.of("asura");

        assertThat(request.repeat()).isEqualTo(1);
        assertThat(request.name()).isEqualTo("asura");
    }

    @Test
    void stripsSurroundingWhitespace() {
        assertThat(new HelloRequest("  asura  ", 2).name()).isEqualTo("asura");
    }

    @Test
    void rejectsBlankName() {
        assertThatThrownBy(() -> new HelloRequest("   ", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }

    @Test
    void rejectsNullName() {
        assertThatThrownBy(() -> new HelloRequest(null, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }

    @Test
    void rejectsRepeatOutOfRange() {
        assertThatThrownBy(() -> new HelloRequest("asura", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("repeat");
        assertThatThrownBy(() -> new HelloRequest("asura", 11))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("repeat");
    }
}
