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
 * 入参校验：只校验"请求形状"，业务规则（金额是否为正、状态能不能跳）不在这里。
 *
 * <p>这层拦截的价值是不必为了一个格式错误的请求去访问 broker。</p>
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
    @DisplayName("金额可以为空（SHIPPED 不涉及金额），由消费端按类型判断")
    void shouldAllowNullAmount() {
        PlaceOrderRequest request = new PlaceOrderRequest("A1", 3, OrderEventType.SHIPPED, null);

        assertThat(validator.validate(request)).isEmpty();
    }
}