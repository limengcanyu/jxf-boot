package org.asura.i18n.exception;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.support.I18nTestSupport;
import org.asura.i18n.utils.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link GlobalExceptionHandler}：异常响应也要跟着请求语言走。
 *
 * <p>这里直接调处理器方法，不走 MockMvc——语言切换本身有 IT 兜着，
 * 单测关心的是两件事：文案是按当前 Locale 重新取的；HTTP 状态码真的写进了响应行
 * （返回裸 {@code Result} 时是 200，客户端会把 400 当成功）。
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
        ResponseEntity<Result<?>> en = handler.handleBusinessException(
                new BusinessException(409, CommonErrorEnum.PARAM_ERROR));
        assertThat(en.getStatusCode().value()).isEqualTo(409);
        assertThat(en.getBody()).isNotNull();
        assertThat(en.getBody().code()).isEqualTo(409);
        assertThat(en.getBody().msg()).isEqualTo("Parameter format error");
        assertThat(en.getBody().data()).isNull();

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleBusinessException(new BusinessException(409, CommonErrorEnum.PARAM_ERROR))
                .getBody().msg()).isEqualTo("参数格式错误");
    }

    @Test
    @DisplayName("未预期异常统一 500，文案是系统繁忙")
    void unexpectedExceptionGetsSystemError() {
        ResponseEntity<Result<?>> en = handler.handleException(new IllegalStateException("boom"));
        assertThat(en.getStatusCode().value()).isEqualTo(500);
        assertThat(en.getBody()).isNotNull();
        assertThat(en.getBody().code()).isEqualTo(500);
        assertThat(en.getBody().msg()).isEqualTo("System is busy, please try again later");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleException(new IllegalStateException("boom")).getBody().msg())
                .isEqualTo("系统繁忙，请稍后重试");
    }

    @Test
    @DisplayName("坏 JSON / 缺必填参数 / 类型不匹配 → 400，不再被 Exception 兜底成 500")
    void clientErrorsAreBadRequest() {
        ResponseEntity<Result<?>> unreadable = handler.handleBadRequest(new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0])));
        ResponseEntity<Result<?>> missingParam = handler.handleBadRequest(
                new MissingServletRequestParameterException("amount", "Integer"));
        ResponseEntity<Result<?>> typeMismatch = handler.handleBadRequest(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "amount", null, null));

        assertThat(unreadable.getStatusCode().value()).isEqualTo(400);
        assertThat(missingParam.getStatusCode().value()).isEqualTo(400);
        assertThat(typeMismatch.getStatusCode().value()).isEqualTo(400);
        assertThat(missingParam.getBody()).isNotNull();
        assertThat(missingParam.getBody().code()).isEqualTo(400);
        assertThat(missingParam.getBody().msg()).isEqualTo("Parameter format error");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleBadRequest(
                new MissingServletRequestParameterException("amount", "Integer")).getBody().msg())
                .isEqualTo("参数格式错误");
    }

    @Test
    @DisplayName("请求方法不支持 → 405，带上被拒的方法名，且文案跟着 Locale 走")
    void methodNotSupportedIs405() {
        ResponseEntity<Result<?>> en = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST"));

        assertThat(en.getStatusCode().value()).isEqualTo(405);
        assertThat(en.getBody()).isNotNull();
        assertThat(en.getBody().code()).isEqualTo(405);
        // 原来是硬编码中文 "请求方法不支持：" + method，Accept-Language: en 也回中文
        assertThat(en.getBody().msg()).isEqualTo("Method not allowed: POST");
        assertThat(en.getBody().data()).isNull();

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("POST"))
                .getBody().msg()).isEqualTo("请求方法不支持：POST");
    }

    @Test
    @DisplayName("路径不存在 → 404，不是 500 系统繁忙")
    void noResourceIs404() {
        ResponseEntity<Result<?>> en = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "No static resource nope.", "nope"));

        assertThat(en.getStatusCode().value()).isEqualTo(404);
        assertThat(en.getBody()).isNotNull();
        assertThat(en.getBody().code()).isEqualTo(404);
        assertThat(en.getBody().msg()).isEqualTo("Path not found: /nope");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(handler.handleNoResource(
                        new NoResourceFoundException(HttpMethod.GET, "No static resource nope.", "nope"))
                .getBody().msg()).isEqualTo("路径不存在：/nope");
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415，点名具体的 Content-Type")
    void mediaTypeNotSupportedIs415() {
        ResponseEntity<Result<?>> en = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(en.getStatusCode().value()).isEqualTo(415);
        assertThat(en.getBody()).isNotNull();
        assertThat(en.getBody().code()).isEqualTo(415);
        assertThat(en.getBody().msg()).contains("Unsupported media type", "text/plain");
    }

}