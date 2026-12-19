package org.asura.knife4j.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 业务异常。
 *
 * <p>状态码是这个异常唯一有意义的信息——{@code GlobalExceptionHandler} 直接拿它当 HTTP 状态，
 * 两个工厂方法写反（比如 {@code notFound} 传了 BAD_REQUEST）不会报错，只会让前端把 404 当参数错处理。
 */
class BusinessExceptionTest {

    @Test
    @DisplayName("badRequest 带 400 与原始提示")
    void badRequest() {
        BusinessException exception = BusinessException.badRequest("姓名不能以「非法」开头");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(exception.getMessage()).isEqualTo("姓名不能以「非法」开头");
    }

    @Test
    @DisplayName("notFound 带 404 与原始提示")
    void notFound() {
        BusinessException exception = BusinessException.notFound("人员不存在");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).isEqualTo("人员不存在");
    }

    @Test
    @DisplayName("构造器接受任意状态码，message 原样传给父类（cause 保持 null）")
    void constructorKeepsStatusAndMessage() {
        BusinessException exception = new BusinessException(HttpStatus.CONFLICT, "冲突");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getMessage()).isEqualTo("冲突");
        assertThat(exception.getCause()).isNull();
    }
}