package org.asura.modulith.structure.shared.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应映射：每个业务异常对应一个固定状态和标题。
 *
 * <p>这里只断言"状态 + 标题"，不断言 detail 文案——detail 会带 id，改格式不该让测试红。
 * 订单不存在这条单独测，因为订单接口走的是真实 servlet 容器（IT），切片测试里够不到。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("订单不存在 → 404，标题“订单不存在”")
    void orderNotFound() {
        ProblemDetail problem = handler.handleOrderNotFound(new OrderNotFoundException(42L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("订单不存在");
        assertThat(problem.getDetail()).contains("42");
    }

    @Test
    @DisplayName("用户不存在 → 404")
    void userNotFound() {
        ProblemDetail problem = handler.handleUserNotFound(new UserNotFoundException(7L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("用户不存在");
    }

    @Test
    @DisplayName("重名 → 409")
    void duplicateUsername() {
        ProblemDetail problem = handler.handleDuplicateUsername(new DuplicateUsernameException("alice"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("用户名已存在");
    }

    @Test
    @DisplayName("商品不存在 → 404")
    void productNotFound() {
        ProblemDetail problem = handler.handleProductNotFound(new ProductNotFoundException(3L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
    }
}