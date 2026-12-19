package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import org.asura.mybatisplus.druid.dynamic.datasource.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.DuplicateTenantException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.InvalidTenantException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.TenantLimitExceededException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.UnknownTenantException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常本身就是 HTTP 语义表：状态码写错，接口回的就是错的码。
 */
class TenantExceptionsTest {

    @Test
    @DisplayName("四个租户异常的状态码与提示")
    void tenantExceptionsCarryHttpSemantics() {
        DuplicateTenantException duplicate = new DuplicateTenantException("tenant_a");
        assertThat(duplicate.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicate).hasMessageContaining("租户已存在");

        InvalidTenantException invalid = new InvalidTenantException("bad key");
        assertThat(invalid.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalid).hasMessage("bad key");

        TenantLimitExceededException limit = new TenantLimitExceededException(8);
        assertThat(limit.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(limit).hasMessageContaining("8");

        UnknownTenantException unknown = new UnknownTenantException("ghost");
        assertThat(unknown.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(unknown).hasMessageContaining("ghost");
    }

    @Test
    @DisplayName("用户不存在是 404，且带上要找的 id")
    void userNotFoundExceptionIsNotFound() {
        UserNotFoundException exception = new UserNotFoundException(42L);

        assertThat(exception.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception).hasMessageContaining("42");
    }
}
