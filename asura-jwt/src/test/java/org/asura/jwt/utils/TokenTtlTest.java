package org.asura.jwt.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 有效期下限校验。
 *
 * <p>这个方法只被签发入口间接调用，返回值在调用方全被忽略（{@code JJwtHsUtils} 与
 * {@code JJwtRsaUtils} 都是 {@code TokenTtl.requireValid(ttl);} 一句）。只测"该抛的抛了"，
 * 把 {@code return ttl} 改成 {@code return null} 照样绿——但那是把"校验并透传"悄悄换成
 * "校验后正常值一并丢掉"，谁哪天改成 {@code Duration valid = requireValid(ttl)} 就直接炸在
 * {@code now.plus(null)} 上。所以这里单独钉住返回值。
 */
class TokenTtlTest {

    @Test
    @DisplayName("合法有效期原样透传：拿到的是同一个对象，不是 null 也不是副本")
    void returnsTheSameTtl() {
        Duration ttl = Duration.ofMinutes(5);

        assertThat(TokenTtl.requireValid(ttl)).isSameAs(ttl);
    }

    @Test
    @DisplayName("null 是显式选择的永不过期，原样放行")
    void nullMeansNeverExpires() {
        assertThat(TokenTtl.requireValid(null)).isNull();
    }

    @Test
    @DisplayName("下限是闭区间：恰好 1 秒合法，差 1 毫秒就拒")
    void lowerBoundIsInclusive() {
        assertThat(TokenTtl.requireValid(TokenTtl.MIN)).isEqualTo(TokenTtl.MIN);
        assertThat(TokenTtl.requireValid(Duration.ofMillis(1001))).isEqualTo(Duration.ofMillis(1001));

        assertThatThrownBy(() -> TokenTtl.requireValid(Duration.ofMillis(999)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1000ms")
                .hasMessageContaining("PT0.999S");
    }

    @Test
    @DisplayName("0 与负数都拒：签出来就是一张当场作废的令牌")
    void zeroAndNegativeAreRejected() {
        assertThatThrownBy(() -> TokenTtl.requireValid(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("永不过期请显式传 null");
        assertThatThrownBy(() -> TokenTtl.requireValid(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PT-1S");
    }
}