package org.asura.mybatisplus.druid.multi.datasource.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 四个异常的 HTTP 语义：状态码是前端分流的唯一依据。
 */
class ApiExceptionsTest {

    @Test
    @DisplayName("BadRequest → 400")
    void badRequest() {
        BadRequestException e = new BadRequestException("参数不对");

        assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(e.getMessage()).isEqualTo("参数不对");
    }

    @Test
    @DisplayName("Conflict → 409")
    void conflict() {
        ConflictException e = new ConflictException("订单号已存在");

        assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("订单号已存在");
    }

    @Test
    @DisplayName("NotFound → 404，of() 拼出「资源 不存在：id」")
    void notFound() {
        ResourceNotFoundException e = ResourceNotFoundException.of("订单", 42L);

        assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(e.getMessage()).isEqualTo("订单 不存在：42");
    }

    @Test
    @DisplayName("ApiException 是受检语义之外的运行时异常，便于事务回滚")
    void isRuntimeException() {
        assertThat(new BadRequestException("x")).isInstanceOf(RuntimeException.class);
    }

}