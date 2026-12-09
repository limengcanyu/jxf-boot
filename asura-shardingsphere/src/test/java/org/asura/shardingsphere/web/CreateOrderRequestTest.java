package org.asura.shardingsphere.web;

import java.math.BigDecimal;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.asura.shardingsphere.web.dto.CreateOrderRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 下单请求体的 Bean Validation 约束：接口层先挡住非法入参，别等落到 H2 才报约束错。
 */
class CreateOrderRequestTest {

    static ValidatorFactory factory;

    static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void acceptsWellFormedRequest() {
        assertThat(validator.validate(new CreateOrderRequest("SO-1", 1L, new BigDecimal("0.01")))).isEmpty();
    }

    @Test
    void rejectsBlankOrderNoAndNonPositiveValues() {
        Set<ConstraintViolation<CreateOrderRequest>> violations =
                validator.validate(new CreateOrderRequest(" ", 0L, new BigDecimal("0.00")));

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("orderNo", "userId", "amount");
    }

    @Test
    void rejectsNullFields() {
        assertThat(validator.validate(new CreateOrderRequest(null, null, null))).hasSize(3);
    }

    @Test
    void toCommandKeepsAllFields() {
        CreateOrderRequest request = new CreateOrderRequest("SO-2", 8L, new BigDecimal("2.50"));

        assertThat(request.toCommand().orderNo()).isEqualTo("SO-2");
        assertThat(request.toCommand().userId()).isEqualTo(8L);
        assertThat(request.toCommand().amount()).isEqualByComparingTo("2.50");
    }
}
