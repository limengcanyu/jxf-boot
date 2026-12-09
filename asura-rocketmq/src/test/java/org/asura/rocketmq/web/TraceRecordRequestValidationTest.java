package org.asura.rocketmq.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.web.dto.TraceRecordRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 只校验请求形状。这些错误如果放过去，要么变成一条脏消息，要么要白跑一趟 broker。
 */
class TraceRecordRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    @DisplayName("合法请求没有校验错误")
    void shouldAcceptValidRequest() {
        TraceRecordRequest request = new TraceRecordRequest(1, TraceStatus.PICKED_UP, "南阳中转场", null);

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    @DisplayName("序号为空被拒绝")
    void shouldRejectNullSequence() {
        assertThat(propertyOf(new TraceRecordRequest(null, TraceStatus.PICKED_UP, "南阳", null)))
                .isEqualTo("sequence");
    }

    @Test
    @DisplayName("序号为 0 被拒绝")
    void shouldRejectZeroSequence() {
        assertThat(propertyOf(new TraceRecordRequest(0, TraceStatus.PICKED_UP, "南阳", null)))
                .isEqualTo("sequence");
    }

    @Test
    @DisplayName("状态为空被拒绝")
    void shouldRejectNullStatus() {
        assertThat(propertyOf(new TraceRecordRequest(1, null, "南阳", null))).isEqualTo("status");
    }

    @Test
    @DisplayName("地点为空被拒绝")
    void shouldRejectBlankLocation() {
        assertThat(propertyOf(new TraceRecordRequest(1, TraceStatus.PICKED_UP, "", null))).isEqualTo("location");
    }

    @Test
    @DisplayName("地点超过 128 字符被拒绝")
    void shouldRejectTooLongLocation() {
        assertThat(propertyOf(new TraceRecordRequest(1, TraceStatus.PICKED_UP, "南".repeat(129), null)))
                .isEqualTo("location");
    }

    @Test
    @DisplayName("发生时间为负数被拒绝")
    void shouldRejectNegativeTimestamp() {
        assertThat(propertyOf(new TraceRecordRequest(1, TraceStatus.PICKED_UP, "南阳", -1L)))
                .isEqualTo("occurredAtEpochMilli");
    }

    @Test
    @DisplayName("省略发生时间时转成轨迹会补当前时间")
    void shouldDefaultTimestampToNow() {
        long before = System.currentTimeMillis();

        var trace = new TraceRecordRequest(1, TraceStatus.PICKED_UP, "南阳", null).toTrace("WB-1");

        assertThat(trace.occurredAtEpochMilli()).isBetween(before, System.currentTimeMillis());
        assertThat(trace.waybillNo()).isEqualTo("WB-1");
    }

    private static String propertyOf(TraceRecordRequest request) {
        Set<ConstraintViolation<TraceRecordRequest>> violations = validator.validate(request);
        assertThat(violations).hasSize(1);
        return violations.iterator().next().getPropertyPath().toString();
    }
}
