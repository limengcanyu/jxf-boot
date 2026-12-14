package org.asura.jwt.constant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Token 字段名常量。
 *
 * <p>这些字符串是签发方与解析方的契约：只改一端（比如后端把 {@code user_id} 写成 {@code userId}），
 * 令牌照样签得出来、验得过，但业务侧取到的永远是 null——所以逐个把字面量断言死。
 */
class TokenConstTest {

    @Test
    @DisplayName("五个字段名与历史令牌保持一致（下划线命名）")
    void fieldNamesAreStable() {
        assertThat(TokenConst.TENANT_ID).isEqualTo("tenant_id");
        assertThat(TokenConst.COMPANY_ID).isEqualTo("company_id");
        assertThat(TokenConst.USER_ID).isEqualTo("user_id");
        assertThat(TokenConst.LOGIN_UUID).isEqualTo("login_uuid");
        assertThat(TokenConst.REQUEST_UUID).isEqualTo("request_uuid");
    }

    @Test
    @DisplayName("默认构造器可见，类本身只是常量容器")
    void isInstantiable() {
        assertThat(new TokenConst()).isNotNull();
    }
}