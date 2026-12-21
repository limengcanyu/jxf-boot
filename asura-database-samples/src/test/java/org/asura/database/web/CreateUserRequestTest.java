package org.asura.database.web;

import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.asura.database.web.dto.CreateUserRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求体约束：接口层先挡住非法入参，别等落库才失败。
 */
class CreateUserRequestTest {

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
        assertThat(validator.validate(new CreateUserRequest("张三", 30, "z@example.com"))).isEmpty();
    }

    @Test
    void reportsEveryBrokenField() {
        Set<ConstraintViolation<CreateUserRequest>> violations =
                validator.validate(new CreateUserRequest(" ", 999, "bad"));

        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("name", "age", "email");
    }

    @Test
    void rejectsNullFields() {
        assertThat(validator.validate(new CreateUserRequest(null, null, null))).hasSize(3);
    }

    @Test
    void rejectsTooLongNameAndEmail() {
        assertThat(validator.validate(new CreateUserRequest("a".repeat(31), 30, "z@example.com")))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactly("name");

        assertThat(validator.validate(new CreateUserRequest("张三", 30, "a".repeat(115) + "@e.com")))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("email");
    }

    @Test
    void toCommandKeepsAllFields() {
        CreateUserRequest request = new CreateUserRequest("李四", 20, "l@example.com");

        assertThat(request.toCommand().name()).isEqualTo("李四");
        assertThat(request.toCommand().age()).isEqualTo(20);
    }
}
