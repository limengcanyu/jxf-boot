package org.asura.jwt;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Claims;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.utils.JJwtHsUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

/**
 * 上下文启动验证。
 *
 * <p>本模块没有 Controller，集成测试的价值在于：真实的 {@code application.properties}
 * （含 {@code spring.profiles.active=dev}）能否把应用拉起来，以及打包后的密钥常量在 Spring 环境里
 * 依然能签发/验签。单元测试全部通过、上下文起不来，是这类工具模块最常见的翻车方式。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AsuraJwtContextIT {

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("使用默认配置启动成功，应用名与 dev profile 都生效")
    void contextLoadsWithDefaultProfile() {
        assertThat(environment.getProperty("spring.application.name")).isEqualTo("spring-boot-jwt");
        assertThat(environment.getActiveProfiles()).contains("dev");
    }

    @Test
    @DisplayName("启动后的上下文里，HS256 令牌往返仍然可用")
    void tokenRoundTripInBootedContext() {
        TokenEntity entity = TokenEntity.builder()
                .tenantId("tenant-1")
                .companyId("company-1")
                .userId("user-1")
                .loginUUID("login-uuid")
                .build();

        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(entity));

        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
    }
}