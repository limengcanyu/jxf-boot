package org.asura.i18n.exception;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.support.I18nTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link BusinessException}：业务码取自枚举的 HTTP 状态、可显式指定、message 取自枚举文案。
 *
 * <p>原来"只给枚举默认 500"，于是参数格式错误（PARAM_ERROR）被报成服务端故障。</p>
 */
class BusinessExceptionTest {

    @BeforeEach
    void setUp() {
        I18nTestSupport.install();
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
        I18nTestSupport.reset();
    }

    @Test
    @DisplayName("只给枚举时业务码取自枚举状态：PARAM_ERROR 是 400，不是 500")
    void defaultCodeComesFromEnum() {
        BusinessException e = new BusinessException(CommonErrorEnum.PARAM_ERROR);

        assertThat(e.getCode()).isEqualTo(400);
        assertThat(e.getErrorEnum()).isEqualTo(CommonErrorEnum.PARAM_ERROR);
        assertThat(e.getMessage()).isEqualTo("Parameter format error");
    }

    @Test
    @DisplayName("没标注状态的枚举仍按 500 处理，不把服务故障误当客户端错误")
    void unmarkedEnumFallsBackTo500() {
        assertThat(new BusinessException(CommonErrorEnum.SYSTEM_ERROR).getCode()).isEqualTo(500);
        assertThat(new BusinessException(CommonErrorEnum.PATH_NOT_FOUND).getCode()).isEqualTo(404);
        assertThat(new BusinessException(CommonErrorEnum.UNSUPPORTED_MEDIA_TYPE).getCode()).isEqualTo(415);
    }

    @Test
    @DisplayName("显式业务码优先，message 仍按当前 Locale 取")
    void explicitCodeWins() {
        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));

        BusinessException e = new BusinessException(409, CommonErrorEnum.SYSTEM_ERROR);

        assertThat(e.getCode()).isEqualTo(409);
        assertThat(e.getMessage()).isEqualTo("系统繁忙，请稍后重试");
    }

}