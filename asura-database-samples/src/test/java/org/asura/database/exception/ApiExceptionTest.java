package org.asura.database.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionTest {

    @Test
    void conflictCarries409AndMessage() {
        ConflictException exception = new ConflictException("邮箱已存在：a@example.com");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(exception).hasMessageContaining("邮箱已存在");
    }

    @Test
    void notFoundCarries404AndMessage() {
        ResourceNotFoundException exception = new ResourceNotFoundException("用户不存在：42");

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception).hasMessageContaining("42");
    }
}
