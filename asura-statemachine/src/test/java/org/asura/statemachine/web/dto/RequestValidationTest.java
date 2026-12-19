package org.asura.statemachine.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 请求体约束：进入业务逻辑之前就挡住明显错误。
 *
 * <p>创建订单只接收"人能填的字段"——{@code orderId}、状态、时间戳都不在 DTO 里，
 * 客户端就算传了也不会被采纳（Jackson 不认识这些字段会直接忽略）。</p>
 */
class RequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("创建订单：orderNo 必填、长度上限 64")
    void createOrderRequest() {
        assertThat(validator.validate(new CreateOrderRequest(" ", null, null)))
                .singleElement()
                .satisfies(violation -> assertThat(violation.getMessage()).isEqualTo("orderNo 不能为空"));

        assertThat(validator.validate(new CreateOrderRequest("N".repeat(65), "a".repeat(65), "r".repeat(201))))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("orderNo", "createdBy", "remark");
    }

    @Test
    @DisplayName("创建订单：合法请求零违规")
    void createOrderRequestValid() {
        assertThat(validator.validate(new CreateOrderRequest("NO-1", "alice", "备注"))).isEmpty();
    }

    @Test
    @DisplayName("发事件：event 必填（空白也算没填）")
    void transitionRequest() {
        assertThat(validator.validate(new TransitionRequest(null)))
                .singleElement()
                .satisfies(violation -> assertThat(violation.getMessage()).isEqualTo("event 不能为空"));
        assertThat(validator.validate(new TransitionRequest("PAY"))).isEmpty();
    }
}