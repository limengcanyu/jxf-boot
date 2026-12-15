package org.asura.ai.alibaba.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.ai.alibaba.dto.response.CommonResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常处理的每个分支。
 *
 * <p>{@code AiApiTest} 已经用真实请求覆盖了 404/405/400 的主干，这里补的是那些
 * <b>很难从 HTTP 层精确制造</b>的分支：字段校验的默认消息为空时怎么兜底、
 * 方法级校验（{@code @Min}）的多个错误怎么拼、415、以及最后那道 500 兜底
 * 必须只回固定文案（堆栈只进日志，不能吐给客户端）。</p>
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static boolean isStatus(ResponseEntity<CommonResponse> response, HttpStatus expected) {
        assertThat(response.getStatusCode()).isEqualTo(expected);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(expected.value());
        return true;
    }

    @Test
    @DisplayName("业务异常：HTTP 状态码取自异常自身（501 不会变成 200）")
    void businessExceptionKeepsItsCode() {
        ResponseEntity<CommonResponse> response = handler.handleBusiness(BusinessException.notImplemented("没接"));

        assertThat(isStatus(response, HttpStatus.NOT_IMPLEMENTED)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("没接");
    }

    @Test
    @DisplayName("字段校验失败：多个错误用分号拼起来")
    void validationJoinsFieldErrors() throws Exception {
        MethodParameter parameter = new MethodParameter(String.class.getMethod("length"), -1);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "chatRequest");
        binding.addError(new FieldError("chatRequest", "message", null, false, null, null, "消息内容不能为空"));
        binding.addError(new FieldError("chatRequest", "temperature", null, false, null, null, "temperature 不能大于 2"));

        ResponseEntity<CommonResponse> response = handler.handleValidation(
                new MethodArgumentNotValidException(parameter, binding));

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("消息内容不能为空；temperature 不能大于 2");
    }

    @Test
    @DisplayName("字段校验：错误没有默认消息时退化成「字段名 不合法」")
    void validationHandlesMissingMessage() throws Exception {
        MethodParameter parameter = new MethodParameter(String.class.getMethod("length"), -1);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "chatRequest");
        binding.addError(new FieldError("chatRequest", "message", null, false, null, null, null));

        ResponseEntity<CommonResponse> response = handler.handleValidation(
                new MethodArgumentNotValidException(parameter, binding));

        assertThat(response.getBody().message()).isEqualTo("message 不合法");
    }

    @Test
    @DisplayName("字段校验：一条错误都没有时也不能回空消息")
    void validationWithNoErrors() throws Exception {
        MethodParameter parameter = new MethodParameter(String.class.getMethod("length"), -1);

        ResponseEntity<CommonResponse> response = handler.handleValidation(
                new MethodArgumentNotValidException(parameter, new BeanPropertyBindingResult(new Object(), "req")));

        assertThat(response.getBody().message()).isEqualTo("参数校验失败");
    }

    @Test
    @DisplayName("方法级校验（@Min/@Max）：消息来自注解，缺省时用「参数不合法」")
    void methodValidationUsesAnnotationMessage() {
        HandlerMethodValidationException ex = mock(HandlerMethodValidationException.class);
        List<MessageSourceResolvable> errors = List.of(
                new DefaultMessageSourceResolvable(null, null, "topK 至少为 1"),
                new DefaultMessageSourceResolvable(null, null, null));
        doReturn(errors).when(ex).getAllErrors();

        ResponseEntity<CommonResponse> response = handler.handleMethodValidation(ex);

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("topK 至少为 1；参数不合法");
    }

    @Test
    @DisplayName("缺少必填参数：消息里带参数名，便于调用方直接修")
    void missingParameterNamesIt() {
        ResponseEntity<CommonResponse> response = handler.handleMissingParam(
                new MissingServletRequestParameterException("query", "String"));

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("缺少必填参数: query");
    }

    @Test
    @DisplayName("参数类型不对：回 400 而不是靠类型转换异常冒到 500")
    void typeMismatchIsBadRequest() throws Exception {
        MethodParameter parameter = new MethodParameter(String.class.getMethod("length"), -1);
        MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "topK", parameter, new NumberFormatException("abc"));

        ResponseEntity<CommonResponse> response = handler.handleTypeMismatch(ex);

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("参数 topK 类型不正确");
    }

    @Test
    @DisplayName("请求体不可解析：只回「格式不正确」，不回 Jackson 的原始报错")
    void notReadableHidesParserDetail() {
        HttpInputMessage input = mock(HttpInputMessage.class);

        ResponseEntity<CommonResponse> response = handler.handleNotReadable(
                new HttpMessageNotReadableException("Unexpected character '{'", input));

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("请求体格式不正确");
    }

    @Test
    @DisplayName("不支持的方法 405、不支持的内容类型 415")
    void methodAndMediaTypeAreMapped() {
        ResponseEntity<CommonResponse> method = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT"));
        assertThat(isStatus(method, HttpStatus.METHOD_NOT_ALLOWED)).isTrue();
        assertThat(method.getBody().message()).isEqualTo("不支持 PUT 方法");

        ResponseEntity<CommonResponse> media = handler.handleMediaType(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));
        assertThat(isStatus(media, HttpStatus.UNSUPPORTED_MEDIA_TYPE)).isTrue();
        assertThat(media.getBody().message()).contains("text/plain");
    }

    @Test
    @DisplayName("兜底 500：只回固定文案，异常细节不外泄")
    void unexpectedHidesDetail() {
        ResponseEntity<CommonResponse> response = handler.handleUnexpected(
                new IllegalStateException("数据库密码是 root/123456"));

        assertThat(isStatus(response, HttpStatus.INTERNAL_SERVER_ERROR)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("服务内部错误").doesNotContain("123456");
    }

    @Test
    @DisplayName("方法级校验但一条错误都没有时，也回「参数校验失败」")
    void methodValidationWithNoErrors() {
        HandlerMethodValidationException ex = mock(HandlerMethodValidationException.class);
        doReturn(List.of()).when(ex).getAllErrors();

        ResponseEntity<CommonResponse> response = handler.handleMethodValidation(ex);

        assertThat(isStatus(response, HttpStatus.BAD_REQUEST)).isTrue();
        assertThat(response.getBody().message()).isEqualTo("参数校验失败");
    }
}
