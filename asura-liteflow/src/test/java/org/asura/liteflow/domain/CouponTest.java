package org.asura.liteflow.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 券码解析：大小写不敏感、空白当没传、不认识的返回 empty（由计价层决定报错还是忽略）。
 */
class CouponTest {

    @Test
    @DisplayName("满 300 减 50 的阈值与面额不能写错——写反了就是白送")
    void thresholdAndOff() {
        assertThat(Coupon.SAVE50.getThreshold()).isEqualByComparingTo(new BigDecimal("300"));
        assertThat(Coupon.SAVE50.getOff()).isEqualByComparingTo(new BigDecimal("50"));
        assertThat(Coupon.SAVE50.getDescription()).isNotBlank();
    }

    @Test
    @DisplayName("券码大小写不敏感，两端空白忽略")
    void parseIsCaseInsensitiveAndTrimmed() {
        assertThat(Coupon.parse("save50")).contains(Coupon.SAVE50);
        assertThat(Coupon.parse("  SAVE50 ")).contains(Coupon.SAVE50);
        assertThat(Coupon.parse("SaVe50")).contains(Coupon.SAVE50);
    }

    @Test
    @DisplayName("没传、空白串、不认识的券都返回 empty，不抛异常")
    void blanksAndUnknownAreEmpty() {
        assertThat(Coupon.parse(null)).isEmpty();
        assertThat(Coupon.parse("")).isEmpty();
        assertThat(Coupon.parse("   ")).isEmpty();
        assertThat(Coupon.parse("FREE")).isEmpty();
    }
}
