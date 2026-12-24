package org.asura.redisson.interfaces.dto;

import org.junit.jupiter.api.DisplayName;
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

    @Test
    @DisplayName("repeat 边界 1 与 10 合法：`<` 写成 `<=` 会让「只回一次」和「回满十次」都 400")
    void acceptsRepeatBoundaries() {
        assertThat(new HelloRequest("asura", 1).repeat()).isEqualTo(1);
        assertThat(new HelloRequest("asura", 10).repeat()).isEqualTo(10);
    }

    @Test
    @DisplayName("超长 name 被拒：repeat 有上限防 CPU，name 也得有上限防带宽")
    void rejectsOverlongName() {
        String tooLong = "x".repeat(HelloRequest.MAX_NAME_LENGTH + 1);

        assertThatThrownBy(() -> new HelloRequest(tooLong, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name")
                .hasMessageContaining(String.valueOf(HelloRequest.MAX_NAME_LENGTH + 1));
    }

    @Test
    @DisplayName("刚好等于上限的 name 能用")
    void acceptsNameAtLimit() {
        String atLimit = "x".repeat(HelloRequest.MAX_NAME_LENGTH);

        assertThat(new HelloRequest(atLimit, 1).name()).hasSize(HelloRequest.MAX_NAME_LENGTH);
    }

    @Test
    @DisplayName("长度是在 strip 之后量的，首尾空格不算进上限")
    void measuresLengthAfterStripping() {
        String padded = "  " + "x".repeat(HelloRequest.MAX_NAME_LENGTH) + "  ";

        assertThat(new HelloRequest(padded, 1).name()).hasSize(HelloRequest.MAX_NAME_LENGTH);
    }

    @Test
    @DisplayName("控制字符被拒：换行会把服务端日志一行变两行")
    void rejectsControlCharacters() {
        assertThatThrownBy(() -> new HelloRequest("ro\nck", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("控制字符");
        assertThatThrownBy(() -> new HelloRequest("ro\tck", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("控制字符");
        assertThatThrownBy(() -> new HelloRequest("ro\u0000ck", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("控制字符");
    }

    @Test
    @DisplayName("全角空格算空白，strip 之后被拦")
    void fullWidthSpaceIsBlankAfterStrip() {
        assertThatThrownBy(() -> new HelloRequest("\u3000\u3000", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }
}
