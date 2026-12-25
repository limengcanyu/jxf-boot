package org.asura.restful.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.asura.restful.dto.response.ApiResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口的每个分支。
 *
 * <p>这个类守的是一条硬约定：**HTTP 状态码与响应体里的 {@code code} 必须一致**。
 * 接口层的用例只能覆盖其中几条（业务异常、校验失败），路径不存在 / 方法不支持 / 媒体类型不支持
 * 这些分支由 Spring 在进入 controller 之前拦截，只有直接调 handler 才跑得到。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("业务异常：状态码按 code 映射，body 的 code 与之一致")
    void handlesBusinessException() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleBusinessException(BusinessException.forbidden("禁止"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody().code()).isEqualTo(403);
        assertThat(response.getBody().message()).isEqualTo("禁止");
    }

    @Test
    @DisplayName("非标准业务码（如 999）回落成 500，而不是把 IllegalArgumentException 抛出去")
    void unknownBusinessCodeFallsBackTo500() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleBusinessException(new BusinessException(999, "自定义码"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        // 注意 body 里仍是原样业务码：调用方能据此区分"未知业务码"与"真的 500"
        assertThat(response.getBody().code()).isEqualTo(999);
    }

    @Test
    @DisplayName("参数校验：字段错误按字段名归集，类级错误按对象名归集")
    void handlesValidationErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "userCreateRequest");
        binding.addError(new FieldError("userCreateRequest", "username", "用户名不能为空"));
        binding.addError(new ObjectError("userCreateRequest", "表单不合法"));

        MethodArgumentNotValidException e = new MethodArgumentNotValidException(
                new MethodParameter(String.class.getMethod("length"), -1), binding);

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleValidationException(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("参数校验失败");
        assertThat(response.getBody().data())
                .containsEntry("username", "用户名不能为空")
                .containsEntry("userCreateRequest", "表单不合法");
    }

    @Test
    @DisplayName("同一字段违反多条约束时消息合并，不是后一条盖掉前一条")
    void mergesMessagesOfSameField() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "userCreateRequest");
        binding.addError(new FieldError("userCreateRequest", "username", "用户名不能为空"));
        binding.addError(new FieldError("userCreateRequest", "username", "用户名长度必须在3-50之间"));

        MethodArgumentNotValidException e = new MethodArgumentNotValidException(
                new MethodParameter(String.class.getMethod("length"), -1), binding);

        assertThat(handler.handleValidationException(e).getBody().data())
                .containsEntry("username", "用户名不能为空; 用户名长度必须在3-50之间");
    }

    @Test
    @DisplayName("内置方法参数校验（HandlerMethodValidationException）：400 而不是被兜底的 500")
    void handlesHandlerMethodValidation() {
        MethodParameter parameter = mock(MethodParameter.class);
        when(parameter.getParameterName()).thenReturn("page");
        ParameterValidationResult result = mock(ParameterValidationResult.class);
        when(result.getMethodParameter()).thenReturn(parameter);
        when(result.getResolvableErrors())
                .thenReturn(List.of(new FieldError("listUsers", "page", "页码必须大于等于1")));

        // 第二个参数拿不到名字（编译时没加 -parameters），key 回落到「参数」
        MethodParameter anonymous = mock(MethodParameter.class);
        when(anonymous.getParameterName()).thenReturn(null);
        ParameterValidationResult unnamed = mock(ParameterValidationResult.class);
        when(unnamed.getMethodParameter()).thenReturn(anonymous);
        when(unnamed.getResolvableErrors())
                .thenReturn(List.of(new FieldError("listUsers", "size", "尺寸不合法")));

        HandlerMethodValidationException e = mock(HandlerMethodValidationException.class);
        when(e.getParameterValidationResults()).thenReturn(List.of(result, unnamed));
        // 类级（跨参数）约束：同样归到「参数」这个 key 下，与上面的消息合并不覆盖
        when(e.getCrossParameterValidationResults())
                .thenReturn(List.of(new FieldError("listUsers", "listUsers", "参数组合不合法")));

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleHandlerMethodValidation(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().message()).isEqualTo("参数校验失败");
        assertThat(response.getBody().data())
                .containsEntry("page", "页码必须大于等于1")
                .containsEntry("参数", "尺寸不合法; 参数组合不合法");
    }

    @Test
    @DisplayName("方法参数约束：key 只留参数名，与内置校验那条路径同形状")
    void handlesConstraintViolations() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        // Hibernate Validator 报的是「方法名.参数名」；这条断言曾经把 listUsers.page 当成契约钉下来，
        // 结果同一个 page=0 走不同校验路径会给客户端两种 key
        when(path.toString()).thenReturn("listUsers.page");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("必须大于等于1");

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleConstraintViolationException(new ConstraintViolationException(Set.of(violation)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("约束校验失败");
        assertThat(response.getBody().data()).containsEntry("page", "必须大于等于1");
    }

    @Test
    @DisplayName("约束路径没有点号（只有参数名）时原样作为 key，不做 substring")
    void constraintPathWithoutDotIsUsedAsIs() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        // 类级约束（类上直接标 @Validated 的字段校验）给的 path 就是字段名，没有「方法名.」
        when(path.toString()).thenReturn("size");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("最大不能超过100");

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleConstraintViolationException(new ConstraintViolationException(Set.of(violation)));

        assertThat(response.getBody().data()).containsEntry("size", "最大不能超过100");
    }

    @Test
    @DisplayName("约束路径以点号结尾时不 substring 成空串，原样保留")
    void constraintPathEndingWithDotIsKept() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        // 点在最后一位：lastDot >= 0 但 substring(lastDot+1) 会是空串，key 就丢了
        when(path.toString()).thenReturn("listUsers.");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("不能为空");

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleConstraintViolationException(new ConstraintViolationException(Set.of(violation)));

        assertThat(response.getBody().data()).containsEntry("listUsers.", "不能为空");
    }

    /** 点在第一位（path 以点开头）也是"能切出参数名"的合法情况，要把点去掉。 */
    @Test
    @DisplayName("约束路径以点号开头时仍取点后的部分")
    void constraintPathStartingWithDotStillYieldsTheName() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        when(path.toString()).thenReturn(".page");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("最小不能小于1");

        ResponseEntity<ApiResponse<java.util.Map<String, String>>> response =
                handler.handleConstraintViolationException(new ConstraintViolationException(Set.of(violation)));

        assertThat(response.getBody().data()).containsEntry("page", "最小不能小于1");
    }

    @Test
    @DisplayName("两条参数校验路径给出同一种 key：客户端不必区分走了哪条")
    void bothValidationPathsUseTheSameKeyShape() {
        ConstraintViolation<?> violation = mock(ConstraintViolation.class);
        Path path = mock(Path.class);
        when(path.toString()).thenReturn("listUsers.size");
        when(violation.getPropertyPath()).thenReturn(path);
        when(violation.getMessage()).thenReturn("最大不能超过100");

        Map<String, String> viaAop = handler
                .handleConstraintViolationException(new ConstraintViolationException(Set.of(violation)))
                .getBody().data();

        MethodParameter parameter = mock(MethodParameter.class);
        when(parameter.getParameterName()).thenReturn("size");
        ParameterValidationResult result = mock(ParameterValidationResult.class);
        when(result.getMethodParameter()).thenReturn(parameter);
        when(result.getResolvableErrors())
                .thenReturn(List.of(new FieldError("listUsers", "size", "最大不能超过100")));
        HandlerMethodValidationException builtin = mock(HandlerMethodValidationException.class);
        when(builtin.getParameterValidationResults()).thenReturn(List.of(result));
        when(builtin.getCrossParameterValidationResults()).thenReturn(List.of());

        Map<String, String> viaSpring = handler.handleHandlerMethodValidation(builtin).getBody().data();

        assertThat(viaAop.keySet()).isEqualTo(viaSpring.keySet()).containsExactly("size");
    }

    @Test
    @DisplayName("缺少必填参数：400 且点名是哪个参数")
    void handlesMissingParameter() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMissingParameterException(
                new MissingServletRequestParameterException("status", "Integer"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("缺少必要参数: status");
    }

    @Test
    @DisplayName("参数类型不匹配：400 且点名是哪个参数")
    void handlesTypeMismatch() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "size", null, new NumberFormatException("abc"));
        assertThat(e).isInstanceOf(TypeMismatchException.class);

        ResponseEntity<ApiResponse<Void>> response = handler.handleTypeMismatchException(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("参数类型错误: size");
    }

    @Test
    @DisplayName("请求体不可读：400，且不泄漏 Jackson 原始消息")
    void handlesUnreadableBody() {
        HttpMessageNotReadableException e =
                new HttpMessageNotReadableException("JSON parse error: x at [Source: ...]", null);

        ResponseEntity<ApiResponse<Void>> response = handler.handleNotReadable(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("请求体格式错误，请检查 JSON 结构");
    }

    @Test
    @DisplayName("小数给 status：400 点名字段，而不是“请检查 JSON 结构”")
    void handlesFractionalStatus() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (0.5) to `int` value"
                        + " (through reference chain: org.asura.restful.dto.request.UserUpdateRequest[\"status\"])"),
                null);

        ResponseEntity<ApiResponse<Void>> response = handler.handleNotReadable(e);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("字段 status 只能是整数，收到小数 0.5");
    }

    @Test
    @DisplayName("小数给整数字段但拿不到引用链：说“该字段”")
    void handlesFractionalValueWithoutReferenceChain() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (2.5) to `int` value"), null);

        assertThat(handler.handleNotReadable(e).getBody().message())
                .isEqualTo("字段 该字段 只能是整数，收到小数 2.5");
    }

    @Test
    @DisplayName("异常没有 message：回通用文案，不 NPE")
    void handlesUnreadableWithoutMessage() {
        // 显式给 null message：readableReason 里的 "message == null ? \"\"" 分支只有这条能覆盖
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(null, null);

        assertThat(handler.handleNotReadable(e).getBody().message())
                .isEqualTo("请求体格式错误，请检查 JSON 结构");
    }

    @Test
    @DisplayName("路径不存在：404，body 里的路径恒为一个前导斜杠")
    void handlesNoResource() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/nope", "/nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().code()).isEqualTo(404);
        // 手工构造的异常带前导斜杠，DispatcherServlet 抛的不带——两种拼出来都只能是 "/nope"
        assertThat(response.getBody().message()).isEqualTo("接口不存在: /nope");
    }

    @Test
    @DisplayName("路径不带前导斜杠时补一个，不会出现 //nope")
    void handleNoResourceWithoutLeadingSlash() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "nope", "nope"));

        assertThat(response.getBody().message()).isEqualTo("接口不存在: /nope");
    }

    @Test
    @DisplayName("方法不支持：405 而不是被兜底的 500")
    void handlesMethodNotSupported() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("POST"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().message()).isEqualTo("不支持的请求方法: POST");
    }

    @Test
    @DisplayName("媒体类型不支持：415")
    void handlesMediaTypeNotSupported() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, java.util.List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().message()).isEqualTo("请用 application/json 提交请求体");
    }

    @Test
    @DisplayName("兜底：未知异常回 500，且消息里不带堆栈")
    void handlesUnexpected() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleException(new IllegalStateException("数据库连接断了"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo(500);
        assertThat(response.getBody().message())
                .isEqualTo("系统内部错误，请稍后重试")
                .doesNotContain("数据库连接断了");
    }

    @Test
    @DisplayName("上传超限：413 而不是 500，body 里带上限字节数")
    void handlesUploadTooLarge() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleUploadTooLarge(new MaxUploadSizeExceededException(10 * 1024 * 1024L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody().code()).isEqualTo(413);
        assertThat(response.getBody().message()).contains("10485760");
    }

    @Test
    @DisplayName("上限未知（-1）时提示里不出现\"-1 字节\"")
    void uploadTooLargeWithoutKnownLimit() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleUploadTooLarge(new MaxUploadSizeExceededException(-1));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody().message()).isEqualTo("上传文件超过大小限制");
    }

    /** 上限恰好是 0 也算"未知"（> 0 才是有效上限），不能拼出"上限 0 字节"。 */
    @Test
    @DisplayName("上限为 0 时同样走简短提示")
    void uploadTooLargeWithZeroLimit() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleUploadTooLarge(new MaxUploadSizeExceededException(0));

        assertThat(response.getBody().message()).isEqualTo("上传文件超过大小限制");
    }

    @Test
    @DisplayName("缺 file 部件：400 并点名缺哪个部件（原来 500）")
    void handlesMissingPart() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleMissingPart(new MissingServletRequestPartException("file"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("缺少文件参数: file");
    }

    @Test
    @DisplayName("multipart 解析失败：400（原来 500）")
    void handlesMultipartFailure() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleMultipart(new MultipartException("the request was rejected because no multipart boundary was found"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).contains("multipart/form-data");
    }

    @Test
    @DisplayName("406 带 JSON body：协商已失败，返回 ApiResponse 会被协商第二次，还是空响应")
    void notAcceptableCarriesBody() {
        ResponseEntity<byte[]> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_XML)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8))
                .contains("\"code\":406")
                .contains("Accept");
    }

    @Test
    @DisplayName("每条错误响应都声明 Content-Type：否则 Accept: application/xml 时 body 写不出去")
    void everyResponseDeclaresJson() {
        assertThat(handler.handleNoResource(
                new org.springframework.web.servlet.resource.NoResourceFoundException(
                        HttpMethod.GET, "No static resource api/nope", "nope"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("DELETE"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleMediaTypeNotSupported(new HttpMediaTypeNotSupportedException("text/plain"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleMissingParameterException(new org.springframework.web.bind.MissingServletRequestParameterException(
                        "page", "Integer")).getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(handler.handleException(new IllegalStateException("x"))
                .getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }
}
