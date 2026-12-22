package org.asura.mongodb.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.MapBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.core.MethodParameter;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口：每条业务错误都要落到"能被调用方正确理解"的状态码和文案上。
 *
 * <p>这个类守的是一条硬约定：<b>400 表示你传错了、404 表示引用的东西不存在、
 * 409 表示当前状态不允许（可重试）、503 表示下游暂时不可用、500 才表示服务端真的出问题</b>。
 * 整改前 7 条业务错误全落在 500；第二轮整改前框架自己的 404/405/415/406/400 全是英文原话。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/mongo/products");

    private static ProblemDetail body(ResponseEntity<ProblemDetail> response) {
        return response.getBody();
    }

    @Test
    @DisplayName("信封三件套：problem+json + about:blank + instance 指回请求路径")
    void envelopeShape() {
        ResponseEntity<ProblemDetail> response = handler.handleNotFound(new ProductNotFoundException("p-1"), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(body(response).getType()).isEqualTo(URI.create("about:blank"));
        assertThat(body(response).getInstance()).isEqualTo(URI.create("/mongo/products"));
    }

    @Test
    @DisplayName("商品不存在：404，detail 保留是哪个 id")
    void notFound() {
        ProblemDetail problem = body(handler.handleNotFound(new ProductNotFoundException("p-1"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
        assertThat(problem.getDetail()).isEqualTo("商品不存在: p-1");
    }

    @Test
    @DisplayName("库存不足：409，detail 带可用与需要数量")
    void insufficientStock() {
        ProblemDetail problem = body(handler.handleInsufficientStock(
                new InsufficientStockException("p-1", 2, 5), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("库存不足");
        assertThat(problem.getDetail()).contains("可用 2").contains("需要 5");
    }

    @Test
    @DisplayName("乐观锁冲突：409 并提示可重试（不是 500 让人去联系运维）")
    void optimisticLock() {
        ProblemDetail problem = body(handler.handleOptimisticLock(
                new OptimisticLockingFailureException("Version mismatch"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("并发更新冲突");
        assertThat(problem.getDetail()).contains("重试");
    }

    @Test
    @DisplayName("事务 WriteConflict：Mongo 标了 TransientTransactionError，必须回 409 可重试而不是 500")
    void writeConflictIsRetryable() {
        // 真机 12 并发实测翻译出来的就是这个形状：DataIntegrityViolationException 包着错误 112
        DataIntegrityViolationException conflict = new DataIntegrityViolationException(
                "Command execution failed on MongoDB server with error 112 (WriteConflict): "
                        + "'Please retry your operation or multi-document transaction.'",
                new IllegalStateException("WriteConflict"));

        ProblemDetail problem = body(handler.handleDataIntegrity(conflict, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("并发更新冲突");
        assertThat(problem.getDetail()).contains("重试");
    }

    @Test
    @DisplayName("非可重试的数据冲突（唯一键重复）：也是 409，但不引导无脑重试")
    void duplicateKeyIsConflict() {
        ProblemDetail problem = body(handler.handleDataIntegrity(
                new DuplicateKeyException("E11000 duplicate key error collection: asura.product"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("数据冲突");
        assertThat(problem.getDetail()).doesNotContain("E11000");
    }

    @Test
    @DisplayName("数据库连不上：503（过一会再来），不是 500（服务器坏了）")
    void dataAccessFailure() {
        ProblemDetail problem = body(handler.handleDataAccessFailure(
                new DataAccessResourceFailureException("Timed out while waiting for a server"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("数据库暂不可用");
        assertThat(problem.getDetail()).doesNotContain("Timed out");
    }

    @Test
    @DisplayName("库存相加溢出：409，不把库存写成负数")
    void overflow() {
        ProblemDetail problem = body(handler.handleOverflow(new ArithmeticException("integer overflow"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("库存溢出");
    }

    @Test
    @DisplayName("参数不合法：400，detail 用业务原话")
    void illegalArgument() {
        ProblemDetail problem = body(handler.handleIllegalArgument(
                new IllegalArgumentException("价格必须大于 0"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("价格必须大于 0");
    }

    @Test
    @DisplayName("坏 JSON：400 明说不是合法 JSON（框架原来只说 Failed to read request）")
    void unreadableSyntax() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException("Unexpected character 'b' (code 98)"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求体无法解析");
        assertThat(problem.getDetail()).contains("不是合法 JSON");
    }

    @Test
    @DisplayName("字段类型错：400 指出字段，且去掉 at [Source: ...] 这段给写代码的人看的尾巴")
    void unreadableTypeMismatch() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalArgumentException("Cannot deserialize value of type `java.math.BigDecimal` "
                        + "from String \"abc\" at [Source: REDACTED; line: 1, column: 20]"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getDetail()).contains("类型").contains("BigDecimal").doesNotContain("[Source");
    }

    @Test
    @DisplayName("未知字段：400 说人话并把字段名平铺到 field，不再拿全类名当「类型不一致」讲")
    void unreadableUnknownFieldIsNamed() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error",
                new UnrecognizedPropertyException("id", "Unrecognized field \"id\" "
                        + "(class org.asura.mongodb.domain.Product), not marked as ignorable"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求体包含未知字段：id，请检查字段拼写");
        assertThat(problem.getProperties()).containsEntry("field", "id");
    }

    @Test
    @DisplayName("请求体异常链自引用（getCause 返回 this）：不死循环，照常出 400")
    void selfCausedBodyErrorDoesNotHang() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new SelfCausedException("boom"), new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("boom");
    }

    @Test
    @DisplayName("未知字段且异常自己没 message：detail 照样点名，不抛 NPE")
    void unknownFieldWithoutMessageStillNamed() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new UnrecognizedPropertyException("id", null), new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getDetail()).isEqualTo("请求体包含未知字段：id，请检查字段拼写");
    }

    @Test
    @DisplayName("同名异常但取不到字段名（或名字为空白）：退回原文，不额外抛错")
    void unknownFieldWithoutNameFallsBack() {
        HttpMessageNotReadableException noGetter = new HttpMessageNotReadableException("JSON parse error",
                new WithoutGetter.UnrecognizedPropertyException(), new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));
        HttpMessageNotReadableException blankName = new HttpMessageNotReadableException("JSON parse error",
                new UnrecognizedPropertyException("   ", "Unrecognized field"), new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail first = body(handler.handleUnreadable(noGetter, request));
        ProblemDetail second = body(handler.handleUnreadable(blankName, request));

        assertThat(first.getDetail()).contains("Unrecognized field").doesNotContain("未知字段");
        assertThat(first.getProperties() == null ? Map.of() : first.getProperties()).doesNotContainKey("field");
        assertThat(second.getDetail()).contains("Unrecognized field");
    }

    @Test
    @DisplayName("getPropertyName 返回的不是字符串：当作取不到名字，退回原文")
    void unknownFieldWithOddNameTypeFallsBack() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new OddName.UnrecognizedPropertyException(), new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadable(e, request));

        assertThat(problem.getDetail()).contains("Unrecognized field").doesNotContain("未知字段");
    }

    @Test
    @DisplayName("?page=abc：400 回参数名和原值")
    void typeMismatch() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "page", null, new NumberFormatException("For input string: \"abc\""));

        ProblemDetail problem = body(handler.handleTypeMismatch(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("page").contains("abc");
    }

    @Test
    @DisplayName("缺必填参数：400 回参数名（框架原话是英文 Required parameter ... is not present）")
    void missingParameter() {
        MissingServletRequestParameterException e = new MissingServletRequestParameterException("quantity", "int");

        ProblemDetail problem = body(handler.handleMissingParameter(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("缺少必需参数");
        assertThat(problem.getDetail()).contains("quantity");
    }

    @Test
    @DisplayName("路径不存在：404 中文「接口不存在」，不照抄 No static resource")
    void noResource() {
        NoResourceFoundException e = new NoResourceFoundException(HttpMethod.GET, "mongo/nope", "/mongo/nope");

        ProblemDetail problem = body(handler.handleNoResource(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("接口不存在");
        assertThat(problem.getDetail()).contains("/mongo/products").doesNotContain("No static resource");
    }

    @Test
    @DisplayName("关掉静态资源映射后走 NoHandlerFoundException：同样是 404")
    void noHandler() {
        NoHandlerFoundException e = new NoHandlerFoundException("GET", "/mongo/nope", new HttpHeaders());

        ProblemDetail problem = body(handler.handleNoHandler(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getDetail()).contains("/mongo/nope");
    }

    @Test
    @DisplayName("405：说清该接口支持哪些方法（supported 可编程读取）")
    void methodNotSupported() {
        HttpRequestMethodNotSupportedException e = new HttpRequestMethodNotSupportedException(
                "PUT", List.of("GET", "POST"));

        ProblemDetail problem = body(handler.handleMethodNotSupported(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("GET/POST").contains("PUT");
        assertThat(problem.getProperties()).containsEntry("supported", List.of("GET", "POST"));
    }

    @Test
    @DisplayName("405 且框架给不出支持列表：也要有可读文案，不能拼出 [] 或 null")
    void methodNotSupportedWithoutSupportedList() {
        ProblemDetail problem = body(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getDetail()).isEqualTo("该接口不支持 PATCH 方法");
        assertThat(problem.getProperties()).containsEntry("supported", List.of());
    }

    @Test
    @DisplayName("415：说清只收什么")
    void mediaTypeNotSupported() {
        HttpMediaTypeNotSupportedException e = new HttpMediaTypeNotSupportedException(
                (MediaType) null, List.of(MediaType.APPLICATION_JSON));

        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(problem.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(problem.getDetail()).contains("application/json").contains("未知类型");
        assertThat(problem.getProperties()).containsKey("supported");
    }

    @Test
    @DisplayName("406：说清只能产出什么（producible 可编程读取）")
    void notAcceptable() {
        HttpMediaTypeNotAcceptableException e = new HttpMediaTypeNotAcceptableException(
                List.of(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON));

        ProblemDetail problem = body(handler.handleNotAcceptable(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE.value());
        assertThat(problem.getTitle()).isEqualTo("无法产出客户端要求的格式");
        assertThat(problem.getDetail()).contains("application/json");
        assertThat(problem.getProperties()).containsKey("producible");
    }

    @Test
    @DisplayName("请求体校验失败：400 + 中文标题 + errors 指明字段（不打这层时框架回英文 Invalid request content）")
    void validationFailure() throws Exception {
        // MapBindingResult 而不是 BeanPropertyBindingResult：后者会去 bean 上找 getter，
        // 而这里只想造"两个字段校验失败"这件事，不需要一个真实的承载对象
        MapBindingResult binding = new MapBindingResult(new java.util.HashMap<>(), "createProductRequest");
        binding.rejectValue("name", "NotBlank", "商品名称不能为空");
        binding.rejectValue("price", "NotNull", "价格不能为空");
        MethodArgumentNotValidException e = new MethodArgumentNotValidException(
                new MethodParameter(Object.class.getMethod("toString"), -1), binding);

        ResponseEntity<ProblemDetail> response = handler.handleValidation(e, request);
        ProblemDetail problem = body(response);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getInstance()).isEqualTo(URI.create("/mongo/products"));
        assertThat(problem.getProperties()).containsEntry("errors",
                Map.of("name", "商品名称不能为空", "price", "价格不能为空"));
    }

    @Test
    @DisplayName("兜底：带 ErrorResponse 的异常保留自己的状态码，英文标题换中文")
    void unexpectedKeepsOwnStatus() {
        ProblemDetail problem = body(handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no route"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("兜底：未知异常 500，且不把异常消息漏给客户端")
    void unexpected() {
        ProblemDetail problem = body(handler.handleUnexpected(new IllegalStateException("Mongo 连接断了"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).isEqualTo("请稍后重试").doesNotContain("Mongo");
    }

    @Test
    @DisplayName("Content-Type 缺失（null）：detail 写「未知类型」，不拼 null 字符串")
    void mediaTypeWithoutContentType() {
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException((MediaType) null, List.of(MediaType.APPLICATION_JSON)), request));

        assertThat(problem.getDetail()).contains("收到 未知类型").doesNotContain("null");
    }

    @Test
    @DisplayName("Content-Type 有值（text/plain）：detail 把它原样写出来，调用方才知道自己发的是什么")
    void mediaTypeWithContentType() {
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                request));

        assertThat(problem.getDetail()).contains("text/plain").contains("application/json");
        assertThat(problem.getProperties()).containsKey("supported");
    }

    @Test
    @DisplayName("状态码认识、但标题已是业务自己的中文：不覆盖它（只换框架默认的英文 reason phrase）")
    void unexpectedWithCustomTitleKept() {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "自定义");
        body.setTitle("业务自己写的标题");

        ProblemDetail problem = body(handler.handleUnexpected(new FakeErrorResponse(body), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("业务自己写的标题");
    }

    @Test
    @DisplayName("非标准状态码（999）：HttpStatus.resolve 为 null 时保留原来的 body，不改标题")
    void unexpectedWithNonStandardStatus() {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(999), "自定义");

        ProblemDetail problem = body(handler.handleUnexpected(new FakeErrorResponse(body), request));

        assertThat(problem.getStatus()).isEqualTo(999);
        assertThat(problem.getTitle()).isNull();
    }

    @Test
    @DisplayName("没有请求上下文时也能造信封，只是不写 instance")
    void envelopeWithoutRequest() {
        ProblemDetail problem = body(handler.handleNotFound(new ProductNotFoundException("p-1"), null));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getInstance()).isNull();
    }

    @Test
    @DisplayName("只带 TransientTransactionError 标签（不含 WriteConflict 字样）也算可重试")
    void transientLabelOnly() {
        ProblemDetail problem = body(handler.handleDataIntegrity(
                new DataIntegrityViolationException("MongoDB error, errorLabels: [TransientTransactionError]"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("并发更新冲突");
    }

    @Test
    @DisplayName("只带 error 112（不含标签）也算可重试")
    void errorCodeOnly() {
        ProblemDetail problem = body(handler.handleDataIntegrity(
                new DataIntegrityViolationException("Command failed with error 112"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("并发更新冲突");
    }

    @Test
    @DisplayName("cause 自己指向自己时不能死循环（沿链找根因必须有终止条件）")
    void selfCausedException() {
        ProblemDetail problem = body(handler.handleDataIntegrity(
                new DataIntegrityViolationException("boom", new SelfCausedException("自引用")), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("数据冲突");
        assertThat(problem.getDetail()).doesNotContain("自引用");
    }

    @Test
    @DisplayName("根因没有 message 时退回类名，不拼出 null")
    void messageLessCause() {
        ProblemDetail problem = body(handler.handleDataIntegrity(
                new DataIntegrityViolationException("boom", new RuntimeException((String) null)), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getDetail()).doesNotContain("null");
    }

    @Test
    @DisplayName("JSON 提前结束也归到「不是合法 JSON」")
    void unreadableUnexpectedEnd() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException("Unexpected end-of-input: expected close marker"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        assertThat(body(handler.handleUnreadable(e, request)).getDetail()).contains("不是合法 JSON");
    }

    /** 一个既是异常、又是 {@link org.springframework.web.ErrorResponse} 的替身：用来测兜底里的状态码分支。 */
    private static final class FakeErrorResponse extends RuntimeException
            implements org.springframework.web.ErrorResponse {

        private final ProblemDetail body;

        private FakeErrorResponse(ProblemDetail body) {
            super("boom");
            this.body = body;
        }

        @Override
        public org.springframework.http.HttpStatusCode getStatusCode() {
            return org.springframework.http.HttpStatusCode.valueOf(body.getStatus());
        }

        @Override
        public ProblemDetail getBody() {
            return body;
        }
    }

    /** cause 指向自己的异常：沿链遍历若不判 {@code cause != cause.getCause()} 会死循环。 */
    private static final class SelfCausedException extends RuntimeException {

        private SelfCausedException(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable getCause() {
            return this;
        }
    }
    /** 与 Jackson 2/3 的 {@code UnrecognizedPropertyException} 同名：按类名识别，不靠 import。 */
    private static final class UnrecognizedPropertyException extends RuntimeException {

        private final String propertyName;

        private UnrecognizedPropertyException(String propertyName, String message) {
            super(message);
            this.propertyName = propertyName;
        }

        public String getPropertyName() {
            return propertyName;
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
