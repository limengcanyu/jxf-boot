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
 * {@link BusinessException}：默认 500、可指定业务码、message 取自枚举文案。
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
    @DisplayName("只给枚举时业务码默认 500")
    void defaultCodeIs500() {
        BusinessException e = new BusinessException(CommonErrorEnum.PARAM_ERROR);

        assertThat(e.getCode()).isEqualTo(500);
        assertThat(e.getErrorEnum()).isEqualTo(CommonErrorEnum.PARAM_ERROR);
        assertThat(e.getMessage()).isEqualTo("Parameter format error");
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