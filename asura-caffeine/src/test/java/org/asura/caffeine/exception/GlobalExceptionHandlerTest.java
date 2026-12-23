package org.asura.caffeine.exception;

import java.lang.reflect.Method;
import java.util.List;

import org.asura.caffeine.dto.ApiErrorResponse;
import org.asura.caffeine.dto.UserDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 逐条钉住每个出口的状态码与 error 码。
 *
 * <p>这里直接调 handler 而不是走 MockMvc：有两个分支只有手工构造异常才到得了——
 * 一是 {@code MethodArgumentNotValidException} 只有全局错误、没有字段错误时的那句兜底文案，
 * 二是 {@code Exception} 兜底本身（业务代码不该有能触发它的入口，但它的状态码必须钉死是 500）。
 */
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("字段校验失败：error 码是 invalid-argument，details 逐字段列出原因")
    void invalidFieldDetails() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new UserDTO(), "user");
        binding.rejectValue("userId", "NotNull", "userId 不能为空");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleInvalid(new MethodArgumentNotValidException(parameter(), binding));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("invalid-argument");
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().details()).isEqualTo("userId: userId 不能为空");
    }

    @Test
    @DisplayName("只有全局错误、没有字段错误时给一句兜底文案，details 不能是空串")
    void invalidGlobalOnly() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new UserDTO(), "user");
        binding.reject("invalid", "整体不合法");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleInvalid(new MethodArgumentNotValidException(parameter(), binding));

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().details()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("路径变量类型错指向具体参数名")
    void typeMismatch() {
        MethodParameter parameter = parameter();
        ResponseEntity<ApiErrorResponse> response = handler.handleTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Long.class, "userId", parameter, null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().details()).isEqualTo("参数 userId 的值无法解析：abc");
    }

    @Test
    @DisplayName("缺必填查询参数是 400，不是 500")
    void missingParameter() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMissingParameter(
                new MissingServletRequestParameterException("keyword", "String"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().details()).isEqualTo("缺少必填参数：keyword");
    }

    @Test
    @DisplayName("未知路径 404 not-found，路径里的斜杠不会拼成两个")
    void noResource() {
        // 构造器第三个参数才是 resourcePath，且它不带前导斜杠
        ResponseEntity<ApiErrorResponse> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("not-found");
        assertThat(response.getBody().details()).isEqualTo("路径不存在：/api/nope");
    }

    @Test
    @DisplayName("方法不支持是 405，不会被 ServletException 的父子关系抬成 500")
    void methodNotSupported() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("method-not-allowed");
    }

    @Test
    @DisplayName("Content-Type 不支持是 415，不会被 ServletException 的父子关系抬成 500")
    void mediaTypeNotSupported() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("unsupported-media-type");
        assertThat(response.getBody().details()).contains("text/plain");
    }

    @Test
    @DisplayName("兜底：状态码仍是 500，但只回通用文案，不透内部异常信息")
    void unexpectedIs500WithGenericMessage() {
        ResponseEntity<ApiErrorResponse> response =
                handler.handleUnexpected(new IllegalStateException("连接池已耗尽，url=jdbc:mysql://10.0.0.1:3306/x"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().error()).isEqualTo("internal-error");
        assertThat(response.getBody().details()).isEqualTo("系统内部错误");
        assertThat(response.getBody().details()).doesNotContain("jdbc");
    }

    @Test
    @DisplayName("小数给 age/userId：400 用 integer-required 点名，不是 malformed-json")
    void fractionalValueIsNamed() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (-0.5) to `int` value"
                        + " (through reference chain: org.asura.caffeine.dto.UserDTO[\"age\"])"),
                new MockHttpInputMessage(new byte[0]));

        ResponseEntity<ApiErrorResponse> response = handler.handleUnreadable(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().error()).isEqualTo("integer-required");
        assertThat(response.getBody().details()).isEqualTo("字段 age 只能是整数，收到小数 -0.5");
    }

    @Test
    @DisplayName("小数给整数字段但拿不到引用链：说“该字段”")
    void fractionalValueWithoutReferenceChain() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (150.9) to `int` value"),
                new MockHttpInputMessage(new byte[0]));

        assertThat(handler.handleUnreadable(e).getBody().details())
                .isEqualTo("字段 该字段 只能是整数，收到小数 150.9");
    }

    @Test
    @DisplayName("异常没有 message：回 malformed-json 通用文案，不 NPE")
    void unreadableWithoutMessage() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                null, null, new MockHttpInputMessage(new byte[0]));

        ResponseEntity<ApiErrorResponse> response = handler.handleUnreadable(e);

        assertThat(response.getBody().error()).isEqualTo("malformed-json");
        assertThat(response.getBody().details()).isEqualTo("请求体不是合法的 JSON，或字段类型不匹配");
    }

    /** 造一个真实的 MethodParameter，getName() 才有值可读 */
    private MethodParameter parameter() {
        Method method = Sample.class.getDeclaredMethods()[0];
        return new MethodParameter(method, 0);
    }

    private static class Sample {
        @SuppressWarnings("unused")
        void handle(Long userId) {
            // 只为拿一个带名字的参数
        }
    }

    @Test
    @DisplayName("406 带 JSON body：交给 Jackson 会再一次协商失败，最后变成 500 + 0 字节")
    void notAcceptableCarriesBody() {
        var exception = new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_XML));

        ResponseEntity<byte[]> response = handler.handleNotAcceptable(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"error\":\"not-acceptable\"")
                .contains("Accept");
    }

    @Test
    @DisplayName("所有错误响应都带 Content-Type：否则 Accept 不兼容时连 404 的 body 都写不出去")
    void everyErrorResponseDeclaresJson() {
        ResponseEntity<ApiErrorResponse> response =
                handler.handleNotFound(new ResourceNotFoundException("user-not-found", "用户不存在：999"));

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("兜底 500 必须留下堆栈：响应里已经拿掉了唯一线索")
    void unexpectedIsLogged(CapturedOutput output) {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnexpected(new IllegalStateException("缓存内部炸了"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        // 改前这个方法没有 log.error，500 时服务端日志里一条都没有
        assertThat(output).contains("未预期的异常").contains("缓存内部炸了");
    }
}
