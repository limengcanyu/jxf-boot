package org.asura.ai.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局异常映射，不启 Spring。
 *
 * <p>这些状态码是前端统一拦截器的契约：401 会踢回登录页，400 提示错误文案，500 弹通用提示。
 * 映射错一个，前端行为就跟着错一片——所以每条分支都要有断言，包括"服务端故障不许装成 400"。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @SuppressWarnings("unused")
    private void sample(String arg) {
    }



    @Test
    @DisplayName("两条都不是\u201c不能为空\u201d时保留先到的那条：不猜，也不丢")
    void keepsFirstMessageWhenNeitherIsBlank() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "email", "邮箱格式不正确"));
        binding.addError(new FieldError("req", "email", "邮箱长度不能超过 255"));
        MethodArgumentNotValidException e = new MethodArgumentNotValidException(null, binding);

        Map<?, ?> details = (Map<?, ?>) handler.handleValidationException(e).getBody().get("details");

        assertThat(details.get("email")).isEqualTo("邮箱格式不正确");
    }
    @Test
    @DisplayName("顺序反过来也一样：先\u201c长度\u201d后\u201c不能为空\u201d，仍然留后者")
    void prefersBlankMessageRegardlessOfOrder() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "username", "用户名长度需在 3-100 之间"));
        binding.addError(new FieldError("req", "username", "用户名不能为空"));
        MethodArgumentNotValidException e = new MethodArgumentNotValidException(null, binding);

        Map<?, ?> details = (Map<?, ?>) handler.handleValidationException(e).getBody().get("details");

        assertThat(details.get("username")).isEqualTo("用户名不能为空");
    }
    @Test
    @DisplayName("同一字段两条校验消息时留\u201c不能为空\u201d：文案与遍历顺序无关")
    void prefersBlankMessageWhenFieldHasTwoViolations() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "username", "用户名不能为空"));
        binding.addError(new FieldError("req", "username", "用户名长度需在 3-100 之间"));
        MethodArgumentNotValidException e = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<Map<String, Object>> res = handler.handleValidationException(e);

        assertThat(res.getBody()).isNotNull();
        Map<?, ?> details = (Map<?, ?>) res.getBody().get("details");
        assertThat(details.get("username")).isEqualTo("用户名不能为空");
    }

    @Test
    @DisplayName("唯一键冲突映射成 409：既不是 400（改格式没用），也不是 500（不是服务故障）")
    void conflictExceptionBecomesConflict() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleConflictException(new ConflictException("用户名已存在"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).containsEntry("error", "用户名已存在").containsEntry("status", 409);
    }

    @Test
    @DisplayName("业务规则拒绝映射成 400，并把文案透出来")
    void businessExceptionBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleBusinessException(new BusinessException("用户名已存在"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody())
                .containsEntry("error", "用户名已存在")
                .containsEntry("status", 400);
    }

    @Test
    @DisplayName("参数不合法（分页越界等）映射成 400")
    void illegalArgumentBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleIllegalArgumentException(new IllegalArgumentException("每页数量必须在 1..200 之间：size=99999"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("status", 400);
        assertThat(String.valueOf(res.getBody())).contains("size=99999");
    }

    @Test
    @DisplayName("密码错误映射成 401，且不把底层异常细节透给前端")
    void badCredentialsBecomesUnauthorized() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleBadCredentialsException(new BadCredentialsException("Bad credentials: rock"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(res.getBody())
                .containsEntry("error", "用户名或密码错误")
                .containsEntry("status", 401);
        assertThat(String.valueOf(res.getBody())).doesNotContain("rock");
    }

    @Test
    @DisplayName("参数校验失败：400，details 里是字段名到提示的映射")
    void validationFailureListsFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "username", "不能为空"));
        binding.addError(new FieldError("request", "email", "格式不对"));
        MethodParameter param = new MethodParameter(
                GlobalExceptionHandlerTest.class.getDeclaredMethod("sample", String.class), 0);

        ResponseEntity<Map<String, Object>> res =
                handler.handleValidationException(new MethodArgumentNotValidException(param, binding));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "参数校验失败").containsEntry("status", 400);
        @SuppressWarnings("unchecked")
        Map<String, String> details = (Map<String, String>) res.getBody().get("details");
        assertThat(details).containsEntry("username", "不能为空").containsEntry("email", "格式不对");
    }

    @Test
    @DisplayName("缺必填参数：400，并点名是哪一个")
    void missingParameterNamesTheParameter() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleMissingParameter(new MissingServletRequestParameterException("page", "int"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "缺少必要参数：page");
    }

    @Test
    @DisplayName("参数类型不对：400，不再是框架那句带类名的英文")
    void typeMismatchReportsParameterAndType() {
        ResponseEntity<Map<String, Object>> res = handler.handleTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Long.class, "page", methodParameter(), null));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "参数 page 的值无法解析为 Long：abc");
    }

    @Test
    @DisplayName("requiredType 缺省时也要给一句人话")
    void typeMismatchWithoutRequiredTypeStillAnswers() {
        ResponseEntity<Map<String, Object>> res = handler.handleTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", null, "page", methodParameter(), null));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(String.valueOf(res.getBody())).contains("合法值");
    }

    @Test
    @DisplayName("坏 JSON：400，裁掉 Jackson 的 at [Source:] 位置串")
    void unreadableBodyDropsJacksonSourcePosition() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalArgumentException("bad token at [Source: (String)\"{\\\"a\\\":}\"; line: 1]"),
                null));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "bad token");
    }

    @Test
    @DisplayName("坏 JSON 完全没有 message 时给通用文案")
    void unreadableBodyWithoutMessageFallsBack() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleUnreadableBody(new HttpMessageNotReadableException("", null));

        assertThat(res.getBody()).containsEntry("error", "请求体无法解析");
    }

    @Test
    @DisplayName("位置串出现在消息第 0 位时不能把整条消息裁成空串")
    void sourcePositionAtStartKeepsMessage() {
        // 修掉 Jackson 位置串的写法是 substring(0, index)，index 为 0 时会切出 ""
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalArgumentException(" at [Source: (String)\"{\"; line: 1, column: 2]"),
                null));

        assertThat(String.valueOf(res.getBody().get("error")))
                .as("裁成空串时前端只看到 400 和一句空白，等于没提示")
                .isNotBlank()
                .contains("[Source:");
    }

    @Test
    @DisplayName("字段名拼错：400，文案点名并单独给出 field，不外漏全类名")
    void unknownFieldIsNamed() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(unreadable(new UnrecognizedPropertyException("id")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "请求体包含未知字段：id，请检查字段拼写");
        assertThat(res.getBody()).containsEntry("field", "id");
    }

    @Test
    @DisplayName("小数给整数字段：400 点名 fileSize，不能把 Jackson 原文回给前端")
    void fractionalValueIsNamed() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (1024.9) to `long` value"
                        + " at [Source: REDACTED; byte offset: #26]"
                        + " (through reference chain: org.asura.ai.entity.Document[\"fileSize\"])"),
                null));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "字段 fileSize 只能是整数，收到小数 1024.9");
        assertThat(res.getBody()).containsEntry("field", "fileSize");
    }

    @Test
    @DisplayName("小数给整数字段但引用链被裁掉：字段名说“该字段”")
    void fractionalValueWithoutReferenceChain() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (3.5) to `int` value"),
                null));

        assertThat(res.getBody()).containsEntry("error", "字段 该字段 只能是整数，收到小数 3.5");
    }

    @Test
    @DisplayName("类名匹配但取不到字段名（或字段名为空白）时退回通用文案")
    void unknownFieldWithoutNameFallsBack() {
        ResponseEntity<Map<String, Object>> noGetter = handler.handleUnreadableBody(unreadable(new WithoutGetter.UnrecognizedPropertyException()));
        ResponseEntity<Map<String, Object>> blankName = handler.handleUnreadableBody(unreadable(new UnrecognizedPropertyException("   ")));

        assertThat(noGetter.getBody()).containsEntry("error", "Unrecognized field");
        assertThat(noGetter.getBody()).doesNotContainKey("field");
        assertThat(blankName.getBody()).containsEntry("error", "Unrecognized field");
    }

    @Test
    @DisplayName("getPropertyName 返回的不是字符串（版本差异）：当作取不到名字，退回通用文案")
    void unknownFieldWithOddNameTypeFallsBack() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(unreadable(new OddName.UnrecognizedPropertyException()));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "Unrecognized field").doesNotContainKey("field");
    }

    @Test
    @DisplayName("cause 自引用（getCause 返回 this）：不死循环，照常出 400")
    void selfCausedExceptionDoesNotHang() {
        ResponseEntity<Map<String, Object>> res = handler.handleUnreadableBody(unreadable(new SelfCausedException("boom")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "boom");
    }

    @Test
    @DisplayName("cause 里 message 为空时不能覆盖外层的")
    void blankOrAbsentCauseMessageKeepsOuter() {
        ResponseEntity<Map<String, Object>> blank = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException("   "), null));
        ResponseEntity<Map<String, Object>> absent = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException((String) null), null));

        assertThat(blank.getBody()).containsEntry("error", "请求体为空");
        assertThat(absent.getBody()).containsEntry("error", "请求体为空");
    }

    @Test
    @DisplayName("非 multipart 上传：400，提示需要什么格式")
    void multipartExceptionBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleMultipartException(new MultipartException("Current request is not a multipart request"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(String.valueOf(res.getBody())).contains("multipart/form-data");
    }

    @Test
    @DisplayName("缺文件部件：400，点名部件名")
    void missingPartNamesThePart() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleMissingPart(new MissingServletRequestPartException("file"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "缺少文件部件：file");
    }

    @Test
    @DisplayName("上传超限映射成 400 并给出可读文案")
    void maxUploadSizeBecomesBadRequest() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleMaxUploadSizeExceededException(new MaxUploadSizeExceededException(1024));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody())
                .containsEntry("error", "上传文件大小超过限制")
                .containsEntry("status", 400);
    }

    @Test
    @DisplayName("按 id 查不到资源：404 且带 {error,status}，不是空 body 的裸 404")
    void resourceNotFoundKeepsEnvelope() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleResourceNotFound(new ResourceNotFoundException("文档不存在：doc-9"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(res.getBody())
                .containsEntry("status", 404)
                .containsEntry("error", "文档不存在：doc-9");
    }

    @Test
    @DisplayName("路径不存在：404，不管 resourcePath 带不带前导斜杠")
    void unknownPathBecomesNotFound() {
        ResponseEntity<Map<String, Object>> absolute = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ResponseEntity<Map<String, Object>> relative = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));

        assertThat(absolute.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(absolute.getBody()).containsEntry("error", "资源不存在：/api/nope");
        assertThat(relative.getBody()).containsEntry("error", "资源不存在：/api/nope");
    }

    @Test
    @DisplayName("方法不支持：405，并列出支持的方法")
    void methodNotSupportedListsSupportedMethods() {
        ResponseEntity<Map<String, Object>> res = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", java.util.List.of("GET", "POST")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(String.valueOf(res.getBody())).contains("POST");
    }

    @Test
    @DisplayName("Content-Type 不对：415，点名收到的类型并列出接受哪些（原来是 500）")
    void mediaTypeNotSupportedBecomes415() {
        ResponseEntity<Map<String, Object>> res = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, java.util.List.of(MediaType.APPLICATION_JSON)));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(res.getBody()).containsEntry("status", 415);
        assertThat(String.valueOf(res.getBody()))
                .contains("text/plain")
                .contains("application/json");
    }

    @Test
    @DisplayName("Content-Type 不对但拿不到接受列表时，写「未知」而不是空数组")
    void mediaTypeNotSupportedWithoutSupportedTypes() {
        ResponseEntity<Map<String, Object>> res = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(String.valueOf(res.getBody())).contains("未知");
    }

    @Test
    @DisplayName("服务端故障一律 500，不再装作 400，也不泄漏内部信息")
    void unexpectedFailureIsMaskedAs500() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleException(new IllegalStateException("connection refused: db:5432"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(res.getBody())
                .containsEntry("error", "系统内部错误")
                .containsEntry("status", 500);
        assertThat(String.valueOf(res.getBody())).doesNotContain("5432");
    }

    private static MethodParameter methodParameter() {
        try {
            return new MethodParameter(GlobalExceptionHandlerTest.class.getDeclaredMethod("sample", String.class), 0);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }
    private static HttpMessageNotReadableException unreadable(Throwable cause) {
        return new HttpMessageNotReadableException(cause.getMessage(), cause, null);
    }

    /** 与 Jackson 2/3 的 {@code UnrecognizedPropertyException} 同名：处理器靠类名识别，不靠 import。 */
    private static final class UnrecognizedPropertyException extends RuntimeException {

        private final String propertyName;

        private UnrecognizedPropertyException(String propertyName) {
            super("Unrecognized field");
            this.propertyName = propertyName;
        }

        public String getPropertyName() {
            return propertyName;
        }
    }


    /** JDK 允许覆盖 getCause()，这里是"cause 链自引用"的最短复现。 */
    private static final class SelfCausedException extends RuntimeException {

        private SelfCausedException(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable getCause() {
            return this;
        }
    }

    /** 只用它的嵌套类名：处理器按 {@code getSimpleName()} 比对，外层前缀会让匹配失败。 */
    private static final class WithoutGetter {

        /** 类名恰好是 UnrecognizedPropertyException，但没有 {@code getPropertyName}（版本差异下取不到名字）。 */
        private static final class UnrecognizedPropertyException extends RuntimeException {

            private UnrecognizedPropertyException() {
                super("Unrecognized field");
            }
        }
    }

    private static final class OddName {

        /** 类名对、方法也在，但返回的不是 String。 */
        private static final class UnrecognizedPropertyException extends RuntimeException {

            private UnrecognizedPropertyException() {
                super("Unrecognized field");
            }

            public Object getPropertyName() {
                return 42;
            }
        }
    }
}
