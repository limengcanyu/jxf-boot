package org.asura.basic.validation;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.asura.basic.aop.SampleController;
import org.asura.basic.dto.ApiResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BindException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一出口的分支：四种 400 + 404 + 405 + 415 + 500 兜底。
 *
 * <p>每一条都对应一种真实请求：字段校验失败、查询参数绑定失败、方法参数约束、
 * body 不是 JSON、路径不存在、以及"剩下的都没接住"。状态码错一位，调用方就会走错重试路径。</p>
 */
class WebValidationExceptionHandlerTest {

    private final WebValidationExceptionHandler handler = new WebValidationExceptionHandler();

    private static BeanPropertyBindingResult bindingResultWith(String field, String message) {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Person(), "person");
        bindingResult.rejectValue(field, "invalid", message);
        return bindingResult;
    }

    @Test
    @DisplayName("@Valid @RequestBody 失败 → 400，多条错误用分号拼接")
    void methodArgumentNotValid() throws Exception {
        Method method = PersonController.class.getMethod("validate", Person.class);
        BeanPropertyBindingResult bindingResult = bindingResultWith("name", "名称不能为空");
        bindingResult.rejectValue("age", "invalid", "年龄不能为空");
        var exception = new MethodArgumentNotValidException(new MethodParameter(method, 0), bindingResult);

        ResponseEntity<ApiResult<Void>> response = handler.handleMethodArgumentNotValid(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("名称不能为空；年龄不能为空");
    }

    @Test
    @DisplayName("表单/查询参数绑定失败 → 400，与 body 校验同一个出口形状")
    void bindException() {
        BindException exception = new BindException(bindingResultWith("age", "年龄不能为空"));

        ResponseEntity<ApiResult<Void>> response = handler.handleBind(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("年龄不能为空");
    }

    @Test
    @DisplayName("方法参数上的约束失败 → 400，消息来自 ConstraintViolation")
    void constraintViolation() {
        Set<ConstraintViolation<Person>> violations =
                Validation.buildDefaultValidatorFactory().getValidator().validate(new Person());
        ConstraintViolationException exception = new ConstraintViolationException(violations);

        ResponseEntity<ApiResult<Void>> response = handler.handleConstraintViolation(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).contains("名称不能为空").contains("年龄不能为空");
    }

    @Test
    @DisplayName("body 不是合法 JSON → 400，且不把 Jackson 的原始报文回给调用方")
    void notReadable() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                "JSON parse error: Unexpected character", new MockHttpInputMessage(new byte[0]));

        ResponseEntity<ApiResult<Void>> response = handler.handleNotReadable(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("请求体格式不正确，需要合法的 JSON");
        assertThat(response.getBody().msg()).doesNotContain("Jackson").doesNotContain("Unexpected");
    }

    @Test
    @DisplayName("小数给整数字段：400 点名 age 与收到的值，不说“JSON 格式不正确”")
    void fractionalValueIsNamed() {
        // getMostSpecificCause() 取到的是最内层的 IllegalArgumentException，
        // 字段名在引用链 (through reference chain: ...["age"]) 里
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (-0.5) to `int` value"
                        + " (through reference chain: org.asura.basic.validation.Person[\"age\"])"),
                new MockHttpInputMessage(new byte[0]));

        ResponseEntity<ApiResult<Void>> response = handler.handleNotReadable(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("字段 age 只能是整数，收到小数 -0.5");
        // 关键：不能再落到"请求体格式不正确，需要合法的 JSON"，JSON 本身没毛病
        assertThat(response.getBody().msg()).doesNotContain("JSON");
    }

    @Test
    @DisplayName("小数给整数字段但拿不到引用链：字段名说“该字段”，不编一个")
    void fractionalValueWithoutReferenceChain() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (1.5) to `int` value"),
                new MockHttpInputMessage(new byte[0]));

        assertThat(handler.handleNotReadable(exception).getBody().msg())
                .isEqualTo("字段 该字段 只能是整数，收到小数 1.5");
    }

    @Test
    @DisplayName("异常没有 message：回通用文案，不 NPE")
    void notReadableWithoutMessage() {
        HttpMessageNotReadableException exception = new HttpMessageNotReadableException(
                null, new MockHttpInputMessage(new byte[0]));

        assertThat(handler.handleNotReadable(exception).getBody().msg())
                .isEqualTo("请求体格式不正确，需要合法的 JSON");
    }

    @Test
    @DisplayName("缺少必填参数 → 400 并点名缺哪个，而不是兜底 500")
    void missingParameter() {
        var exception = new org.springframework.web.bind.MissingServletRequestParameterException("tenantId", "String");

        ResponseEntity<ApiResult<Void>> response = handler.handleMissingParameter(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("缺少必填参数：tenantId");
    }

    @Test
    @DisplayName("参数类型不匹配 → 400 并点名哪个参数")
    void typeMismatch() {
        var exception = new org.springframework.web.method.annotation.MethodArgumentTypeMismatchException(
                "abc", Integer.class, "page", null, new NumberFormatException("For input string: abc"));

        ResponseEntity<ApiResult<Void>> response = handler.handleTypeMismatch(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("参数格式不正确：page");
    }

    @Test
    @DisplayName("方法不支持 → 405，不是 500")
    void methodNotSupported() {
        ResponseEntity<ApiResult<Void>> response = handler.handleMethodNotSupported(
                new org.springframework.web.HttpRequestMethodNotSupportedException("GET"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().code()).isEqualTo(405);
        assertThat(response.getBody().msg()).contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415，不是 500")
    void mediaTypeNotSupported() {
        ResponseEntity<ApiResult<Void>> response = handler.handleMediaTypeNotSupported(
                // 单 String 构造器传的是 message，getContentType() 仍是 null；
                // 要有类型必须用 (MediaType, List<MediaType>) 这个重载
                new org.springframework.web.HttpMediaTypeNotSupportedException(
                        org.springframework.http.MediaType.TEXT_PLAIN, java.util.List.of()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().code()).isEqualTo(415);
        assertThat(response.getBody().msg()).contains("text/plain");
    }

    @Test
    @DisplayName("路径不存在 → 404，并带上请求路径（不是兜底 500）")
    void notFound() {
        NoResourceFoundException exception = // 构造器是 (HttpMethod, message, resourcePath)：第三个参数才是路径，且不带前导斜杠
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope.", "api/nope");

        ResponseEntity<ApiResult<Void>> response = handler.handleNotFound(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().code()).isEqualTo(404);
        // getResourcePath() 不带前导斜杠，handler 补一个，msg 才是可点击的完整路径
        assertThat(response.getBody().msg()).isEqualTo("接口不存在：/api/nope");
    }

    @Test
    @DisplayName("兜底 → 500，只给固定文案，堆栈留在日志里")
    void fallback() {
        ResponseEntity<ApiResult<Void>> response = handler.handleOthers(new IllegalStateException("内部细节"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo(500);
        assertThat(response.getBody().msg()).isEqualTo("服务器内部错误");
        assertThat(response.getBody().msg()).doesNotContain("内部细节");
    }

    @Test
    @DisplayName("controller 方法参数约束失败（Framework 6.1+ 内置校验）→ 400，不是兜底 500")
    void handlerMethodValidation() throws Exception {
        Method method = SampleController.class.getMethod("compute", String.class, String.class, String.class);
        ParameterValidationResult result = new ParameterValidationResult(
                new MethodParameter(method, 0),
                "",
                List.of(new DefaultMessageSourceResolvable(new String[0], new Object[0], "租户不能为空")),
                null, null, null, null);
        MethodValidationResult validation = MethodValidationResult.create(new SampleController(null), method, List.of(result));

        ResponseEntity<ApiResult<Void>> response =
                handler.handleHandlerMethodValidation(new HandlerMethodValidationException(validation));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("租户不能为空");
    }

    @Test
    @DisplayName("406 也必须带 body：返回 ApiResult 会被再协商一次，又变成空响应")
    void notAcceptableCarriesJsonBody() {
        var exception = new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_XML));

        ResponseEntity<byte[]> response = handler.handleNotAcceptable(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        // 关键：显式给具体媒体类型，Spring 才会跳过 Accept 协商直接用字节数组
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        String body = new String(response.getBody(), StandardCharsets.UTF_8);
        assertThat(body).contains("\"code\":406").contains("Accept");
    }
}
