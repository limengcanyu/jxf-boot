package org.asura.i18n.exception;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.support.I18nTestSupport;
import org.asura.i18n.utils.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link GlobalExceptionHandler}：异常响应也要跟着请求语言走。
 *
 * <p>这里直接调处理器方法，不走 MockMvc——语言切换本身有 IT 兜着，
 * 单测关心的是"重新取一遍文案"这件事有没有做。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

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
    @DisplayName("业务异常按当前 Locale 重新取文案，保留业务码")
    void businessExceptionIsLocalized() {
        Result<?> en = handler.handleBusinessException(new BusinessException(409, CommonErrorEnum.PARAM_ERROR));
        assertThat(en.code()).isEqualTo(409);
        assertThat(en.msg()).isEqualTo("Parameter format error");
        assertThat(en.data()).isNull();

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        Result<?> zh = handler.handleBusinessException(new BusinessException(409, CommonErrorEnum.PARAM_ERROR));
        assertThat(zh.msg()).isEqualTo("参数格式错误");
    }

    @Test
    @DisplayName("未预期异常统一 500，文案是系统繁忙")
    void unexpectedExceptionGetsSystemError() {
        Result<?> en = handler.handleException(new IllegalStateException("boom"));
        assertThat(en.code()).isEqualTo(500);
        assertThat(en.msg()).isEqualTo("System is busy, please try again later");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleException(new IllegalStateException("boom")).msg())
                .isEqualTo("系统繁忙，请稍后重试");
    }

    @Test
    @DisplayName("坏 JSON / 缺必填参数 / 类型不匹配 → 400，不再被 Exception 兜底成 500")
    void clientErrorsAreBadRequest() {
        Result<?> unreadable = handler.handleBadRequest(new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0])));
        Result<?> missingParam = handler.handleBadRequest(
                new MissingServletRequestParameterException("amount", "Integer"));
        Result<?> typeMismatch = handler.handleBadRequest(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "amount", null, null));

        assertThat(unreadable.code()).isEqualTo(400);
        assertThat(missingParam.code()).isEqualTo(400);
        assertThat(typeMismatch.code()).isEqualTo(400);
        assertThat(missingParam.msg()).isEqualTo("Parameter format error");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleBadRequest(
                new MissingServletRequestParameterException("amount", "Integer")).msg())
                .isEqualTo("参数格式错误");
    }

    @Test
    @DisplayName("请求方法不支持 → 405，带上被拒的方法名")
    void methodNotSupportedIs405() {
        Result<?> result = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST"));

        assertThat(result.code()).isEqualTo(405);
        assertThat(result.msg()).contains("请求方法不支持", "POST");
        assertThat(result.data()).isNull();
    }

}