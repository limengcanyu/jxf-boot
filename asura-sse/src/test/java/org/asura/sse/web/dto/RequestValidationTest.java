package org.asura.sse.web.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.asura.sse.domain.OrderStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求体校验：注解不生效时错误会一路进到 service，变成 500 或者一个叫 "" 的频道。
 */
class RequestValidationTest {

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
    @DisplayName("频道不能为空、不能超过 64 字符")
    void subscribeRequestValidatesChannel() {
        assertThat(messages(new SubscribeRequest(null))).containsExactly("频道不能为空");
        assertThat(messages(new SubscribeRequest("   "))).containsExactly("频道不能为空");
        assertThat(messages(new SubscribeRequest("x".repeat(65)))).containsExactly("频道名不能超过 64 字符");
        assertThat(messages(new SubscribeRequest("orders"))).isEmpty();
        assertThat(messages(new SubscribeRequest("x".repeat(64)))).as("边界值应通过").isEmpty();
    }

    @Test
    @DisplayName("改状态请求：status 必填，remark 允许为空但不能超过 200 字符")
    void updateOrderStatusRequestValidatesFields() {
        assertThat(messages(new UpdateOrderStatusRequest(null, null))).containsExactly("状态不能为空");
        assertThat(messages(new UpdateOrderStatusRequest(OrderStatus.PAID, "x".repeat(201))))
                .containsExactly("备注不能超过 200 字符");
        assertThat(messages(new UpdateOrderStatusRequest(OrderStatus.PAID, null))).isEmpty();
        assertThat(messages(new UpdateOrderStatusRequest(OrderStatus.PAID, "x".repeat(200)))).isEmpty();
    }

    private static Set<String> messages(Object bean) {
        return validator.validate(bean).stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }
}