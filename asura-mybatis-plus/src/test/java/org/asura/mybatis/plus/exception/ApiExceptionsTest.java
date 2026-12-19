package org.asura.mybatis.plus.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常族的语义：状态码由 {@code ApiExceptionHandler} 按类型映射，
 * 所以"哪个类代表 4xx 多少"这件事只能靠类型本身钉住。
 */
class ApiExceptionsTest {

    @Test
    void userNotFoundIsAResourceNotFoundAndCarriesId() {
        UserNotFoundException ex = new UserNotFoundException(42L);

        assertThat(ex).isInstanceOf(ResourceNotFoundException.class).isInstanceOf(ApiException.class);
        assertThat(ex.getMessage()).contains("42");
    }

    @Test
    void eachSubtypeKeepsItsMessage() {
        assertThat(new BadRequestException("bad").getMessage()).isEqualTo("bad");
        assertThat(new ConflictException("conflict").getMessage()).isEqualTo("conflict");
        assertThat(new ResourceNotFoundException("missing").getMessage()).isEqualTo("missing");
    }

    @Test
    void apiExceptionCanWrapCause() {
        IllegalStateException cause = new IllegalStateException("db down");

        ApiException ex = new ApiException("wrapped", cause) {
        };

        assertThat(ex.getCause()).isSameAs(cause);
        assertThat(ex.getMessage()).isEqualTo("wrapped");
    }
}