package org.asura.jwt.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Token 载荷实体。
 *
 * <p>Lombok 的 {@code @Builder} 只给 builder 赋值、{@code @NoArgsConstructor} 给反序列化用，
 * 两条路径都要验证：很多场景（Jackson 反序列化、MyBatis 映射）走的是无参构造 + setter，
 * 一旦哪个字段漏了 setter，症状是令牌里字段变 null 而不是报错。
 */
class TokenEntityTest {

    @Test
    @DisplayName("builder 四个字段都落到实例上")
    void builderSetsAllFields() {
        TokenEntity entity = TokenEntity.builder()
                .tenantId("tenant-1")
                .companyId("company-1")
                .userId("user-1")
                .loginUUID("login-uuid")
                .build();

        assertThat(entity.getTenantId()).isEqualTo("tenant-1");
        assertThat(entity.getCompanyId()).isEqualTo("company-1");
        assertThat(entity.getUserId()).isEqualTo("user-1");
        assertThat(entity.getLoginUUID()).isEqualTo("login-uuid");
    }

    @Test
    @DisplayName("无参构造 + setter 也能承载全部字段")
    void noArgsConstructorWithSetters() {
        TokenEntity entity = new TokenEntity();
        entity.setTenantId("tenant-1");
        entity.setCompanyId("company-1");
        entity.setUserId("user-1");
        entity.setLoginUUID("login-uuid");

        assertThat(entity).isEqualTo(new TokenEntity("tenant-1", "company-1", "user-1", "login-uuid"));
    }

    @Test
    @DisplayName("equals/hashCode 按四个字段比较，toString 带出字段名")
    void equalityAndToString() {
        TokenEntity left = new TokenEntity("tenant-1", "company-1", "user-1", "login-uuid");
        TokenEntity same = new TokenEntity("tenant-1", "company-1", "user-1", "login-uuid");
        TokenEntity other = new TokenEntity("tenant-1", "company-1", "user-2", "login-uuid");

        assertThat(left).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(other);
        assertThat(left.toString())
                .contains("tenantId", "companyId", "userId", "loginUUID", "login-uuid");
    }

    @Test
    @DisplayName("requireUserId 返回自身，链式调用不会拿到 null")
    void requireUserIdReturnsSelfForChaining() {
        TokenEntity entity = new TokenEntity();
        entity.setUserId("user-1");

        assertThat(entity.requireUserId()).isSameAs(entity);
    }

    @Test
    @DisplayName("requireUserId 拦 null 与空白 userId")
    void requireUserIdRejectsBlankUserId() {
        TokenEntity missing = new TokenEntity();
        assertThatThrownBy(missing::requireUserId)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");

        TokenEntity blank = new TokenEntity();
        blank.setUserId("   ");
        assertThatThrownBy(blank::requireUserId)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");
    }

    @Test
    @DisplayName("空实例的字段全是 null，不抛异常")
    void emptyInstanceHasNullFields() {
        TokenEntity entity = new TokenEntity();

        assertThat(entity.getTenantId()).isNull();
        assertThat(entity.getCompanyId()).isNull();
        assertThat(entity.getUserId()).isNull();
        assertThat(entity.getLoginUUID()).isNull();
    }
}