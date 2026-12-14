package org.asura.jwt.constant;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 常量类。
 *
 * <p>这些常量全是 static final，引用处会被 javac 内联，所以测试里"读过一次"并不代表类被初始化过——
 * 必须真正碰一下非编译期常量（{@code JWT_ID}）才能覆盖到静态初始化块。
 *
 * <p>值本身也要断言：TTL 单位是毫秒，写错成秒不会报错，只会让令牌 1000 倍提前过期。
 */
class JwtConstTest {

    @Test
    @DisplayName("静态初始化会生成一个合法 UUID 作为 JWT_ID")
    void generatesJwtIdOnClassInitialization() {
        assertThat(UUID.fromString(JwtConst.JWT_ID)).isNotNull();
        // 同一个 Class 只初始化一次，两次读取必须是同一个值
        assertThat(JwtConst.JWT_ID).isSameAs(JwtConst.JWT_ID);
    }

    @Test
    @DisplayName("HS256 密钥与 JWT_SECRET 是同一串，且长度满足 32 字节下限")
    void secretKeyMatchesSecretAndIsLongEnough() {
        assertThat(JwtConst.SECRET_KEY).isEqualTo(JwtConst.JWT_SECRET);
        assertThat(JwtConst.SECRET_KEY.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isGreaterThanOrEqualTo(32);
    }

    @Test
    @DisplayName("时间常量单位是毫秒，刷新令牌比访问令牌活得久")
    void timeConstantsAreInMilliseconds() {
        assertThat(JwtConst.JWT_TTL).isEqualTo(60 * 60 * 1000);
        assertThat(JwtConst.TOKEN_EXPIRE_TIME).isEqualTo(5 * 60 * 1000L);
        assertThat(JwtConst.REFRESH_TOKEN_EXPIRE_TIME).isEqualTo(10 * 60 * 1000L);
        assertThat(JwtConst.REFRESH_TOKEN_EXPIRE_TIME).isGreaterThan(JwtConst.TOKEN_EXPIRE_TIME);
        assertThat(JwtConst.ISSUER).isEqualTo("rock");
    }

    @Test
    @DisplayName("私有构造器可反射调用，防止被实例化")
    void constructorIsPrivate() throws Exception {
        Constructor<JwtConst> constructor = JwtConst.class.getDeclaredConstructor();
        assertThat(constructor.canAccess(null)).isFalse();
        constructor.setAccessible(true);
        assertThat(constructor.newInstance()).isNotNull();
    }
}