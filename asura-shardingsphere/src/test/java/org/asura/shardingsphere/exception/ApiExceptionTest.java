package org.asura.shardingsphere.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionTest {

    @Test
    void conflictCarries409() {
        ConflictException exception = new ConflictException("订单号已存在");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception.getMessage()).isEqualTo("订单号已存在");
    }

    @Test
    void notFoundCarries404AndFormatsResourceName() {
        ResourceNotFoundException exception = new ResourceNotFoundException("订单不存在：42");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).contains("订单").contains("42");
    }
}
