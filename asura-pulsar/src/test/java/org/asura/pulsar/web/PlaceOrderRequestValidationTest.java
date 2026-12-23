package org.asura.pulsar.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.Set;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.pulsar.web.dto.PlaceOrderRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 入参校验：管"请求形状"，外加一条能从请求本身判死的业务规则——事件类型要求金额时金额必须为正数。
 *
 * <p>这层拦截的价值是不必为了一个注定失败的事件去访问 broker：不拦的话接口照样回 202，
 * 消息进 broker、消费端拒绝、重试用尽后进死信，调用方以为已经受理。</p>
 *
 * <p>状态能不能跳这类"要看当前状态"的规则仍然只在消费端，请求里看不出当前状态。</p>
 */
class PlaceOrderRequestValidationTest {

    private static jakarta.validation.ValidatorFactory factory;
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
        PlaceOrderRequest request = new PlaceOrderRequest("A1", 1, OrderEventType.CREATED, new BigDecimal("1.00"));

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    @DisplayName("订单号为空被拒绝")
    void shouldRejectBlankOrderId() {
        Set<ConstraintViolation<PlaceOrderRequest>> violations =
                validator.validate(new PlaceOrderRequest("", 1, OrderEventType.CREATED, BigDecimal.ONE));

        assertThat(violations).singleElement()
                .extracting(violation -> violation.getPropertyPath().toString())
                .isEqualTo("orderId");
    }

    @Test
    @DisplayName("序号小于 1 被拒绝")
    void shouldRejectNonPositiveSequence() {
        Set<ConstraintViolation<PlaceOrderRequest>> violations =
                validator.validate(new PlaceOrderRequest("A1", 0, OrderEventType.CREATED, BigDecimal.ONE));

        assertThat(violations).singleElement()
                .extracting(violation -> violation.getPropertyPath().toString())
                .isEqualTo("sequence");
    }

    @Test
    @DisplayName("事件类型为空被拒绝")
    void shouldRejectNullType() {
        Set<ConstraintViolation<PlaceOrderRequest>> violations =
                validator.validate(new PlaceOrderRequest("A1", 1, null, BigDecimal.ONE));

        assertThat(violations).singleElement()
                .extracting(violation -> violation.getPropertyPath().toString())
                .isEqualTo("type");
    }

    @Test
    @DisplayName("SHIPPED 不带金额可以通过（纯状态推进），带金额也不报错")
    void shouldAllowNullAmount() {
        PlaceOrderRequest request = new PlaceOrderRequest("A1", 3, OrderEventType.SHIPPED, null);

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    @DisplayName("CREATED 不带金额被拒绝——这条事件在消费端注定失败")
    void shouldRejectMissingAmountForCreated() {
        Set<ConstraintViolation<PlaceOrderRequest>> violations =
                validator.validate(new PlaceOrderRequest("A1", 1, OrderEventType.CREATED, null));

        assertThat(violations).singleElement().satisfies(violation -> {
            assertThat(violation.getPropertyPath().toString()).isEqualTo("amountConsistentWithType");
            assertThat(violation.getMessage()).contains("amount").contains("SHIPPED");
        });
    }

    @Test
    @DisplayName("金额为零或负数被拒绝（PAID、CANCELLED 同理）")
    void shouldRejectNonPositiveAmount() {
        for (OrderEventType type : new OrderEventType[] {
                OrderEventType.CREATED, OrderEventType.PAID, OrderEventType.CANCELLED}) {
            assertThat(validator.validate(new PlaceOrderRequest("A1", 1, type, BigDecimal.ZERO)))
                    .as("%s 金额为零", type)
                    .singleElement()
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .isEqualTo("amountConsistentWithType");
            assertThat(validator.validate(new PlaceOrderRequest("A1", 1, type, new BigDecimal("-1.00"))))
                    .as("%s 金额为负", type)
                    .singleElement()
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .isEqualTo("amountConsistentWithType");
        }
    }
}