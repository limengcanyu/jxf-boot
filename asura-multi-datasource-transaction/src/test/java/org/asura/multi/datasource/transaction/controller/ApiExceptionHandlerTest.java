package org.asura.multi.datasource.transaction.controller;

import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到问题详情（problem+json）的映射，纯单元。
 *
 * <p>重点有三处：①{@link DuplicateKeyException} 是 {@link DataIntegrityViolationException} 的子类，
 * 两个方法必须都在，否则"重复创建"悄悄变成 400；②{@link MethodArgumentTypeMismatchException} 是
 * {@link IllegalArgumentException} 的子类，不单独接就会把 Spring 的英文原话
 * {@code Invalid boolean value [abc]} 当 detail 回出去；③<b>乐观锁冲突必须是 409</b>——
 * 原来没有处理器，它掉进容器 {@code /error} 变成带堆栈的 500。
 */
class ApiExceptionHandlerTest {

    private static final String PATH = "/platform-salary-item";

    private static final HttpInputMessage NO_BODY = null;

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        return request;
    }

    /** 每条错误响应都要满足的四个契约：状态码、problem+json、中文标题、instance 指回路径。 */
    private static ProblemDetail assertEnvelope(ResponseEntity<ProblemDetail> res, HttpStatus status, String title) {
        assertThat(res.getStatusCode()).isEqualTo(status);
        assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ProblemDetail body = res.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getStatus()).isEqualTo(status.value());
        assertThat(body.getTitle()).isEqualTo(title);
        assertThat(body.getType()).hasToString("about:blank");
        assertThat(body.getInstance()).hasToString(PATH);
        return body;
    }

    @Test
    @DisplayName("资源不存在 → 404，而不是 500（也不是空 body）")
    void resourceNotFoundIs404() {
        ProblemDetail body = assertEnvelope(
                handler.handleNotFound(new ResourceNotFoundException("薪资项不存在：NOPE"), request("GET", PATH)),
                HttpStatus.NOT_FOUND, "资源不存在");

        assertThat(body.getDetail()).isEqualTo("薪资项不存在：NOPE");
    }

    @Test
    @DisplayName("乐观锁冲突 → 409「数据已被并发修改」，不是带堆栈的 500")
    void optimisticLockIsConflict() {
        ProblemDetail body = assertEnvelope(handler.handleOptimisticLock(
                        new OptimisticLockingFailureException("薪资项已被并发修改，请重试：itemCode=RACE1，version=1"),
                        request("POST", PATH)),
                HttpStatus.CONFLICT, "数据已被并发修改");

        assertThat(body.getDetail()).contains("RACE1").contains("请重试");
    }

    @Test
    @DisplayName("乐观锁异常没有 message 时也要有可读的话")
    void optimisticLockWithoutMessageFallsBack() {
        ProblemDetail body = assertEnvelope(
                handler.handleOptimisticLock(new OptimisticLockingFailureException((String) null), request("POST", PATH)),
                HttpStatus.CONFLICT, "数据已被并发修改");

        assertThat(body.getDetail()).isEqualTo("数据已被并发修改，请重试");
    }

    @Test
    @DisplayName("唯一键冲突 → 409，不能退化成 400")
    void duplicateKeyIsConflict() {
        ProblemDetail body = assertEnvelope(handler.handleDuplicate(
                        new DuplicateKeyException("Duplicate entry 'X' for key 'uk'"), request("POST", PATH)),
                HttpStatus.CONFLICT, "记录已存在");

        assertThat(body.getDetail()).isEqualTo("记录已存在，不能重复创建");
    }

    @Test
    @DisplayName("其它完整性错误 → 400，并带出数据库原话方便定位列")
    void otherIntegrityViolationIs400() {
        ProblemDetail body = assertEnvelope(handler.handleIntegrity(
                        new DataIntegrityViolationException("insert failed",
                                new RuntimeException("Data too long for column 'item_name' at row 1")),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "数据不满足约束");

        assertThat(body.getDetail()).contains("Data too long for column 'item_name'");
    }

    @Test
    @DisplayName("完整性错误没有 cause 时给兜底话，不能把 null 塞进 detail")
    void integrityViolationWithoutCauseFallsBack() {
        ProblemDetail body = assertEnvelope(
                handler.handleIntegrity(new DataIntegrityViolationException("insert failed"), request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "数据不满足约束");

        assertThat(body.getDetail()).isEqualTo("insert failed");
    }

    @Test
    @DisplayName("完整性错误的 cause 自身没有 message 时同样兜底")
    void integrityViolationWithMessagelessCauseFallsBack() {
        ProblemDetail body = assertEnvelope(handler.handleIntegrity(
                        new DataIntegrityViolationException("insert failed", new RuntimeException((String) null)),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "数据不满足约束");

        assertThat(body.getDetail()).isEqualTo("数据不满足约束");
    }

    @Test
    @DisplayName("参数不合法 → 400，detail 用业务自己的中文话术")
    void illegalArgumentIs400() {
        ProblemDetail body = assertEnvelope(handler.handleIllegalArgument(
                        new IllegalArgumentException("itemCode 长度不能超过 20，实际 30"), request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求参数不合法");

        assertThat(body.getDetail()).isEqualTo("itemCode 长度不能超过 20，实际 30");
    }

    @Test
    @DisplayName("业务执行到一半失败 → 500，且只回固定话术，不漏内部细节")
    void illegalStateIs500WithoutLeakingDetails() {
        ProblemDetail body = assertEnvelope(handler.handleIllegalState(
                        new IllegalStateException("模拟业务失败：两个库都写了，现在回滚"), request("POST", PATH)),
                HttpStatus.INTERNAL_SERVER_ERROR, "业务执行失败");

        assertThat(body.getDetail()).isEqualTo("处理失败，相关写入已全部回滚，请整单重试");
    }

    @Test
    @DisplayName("?failAfter=abc → 400 回参数名与原值，不是 Invalid boolean value [abc]")
    void typeMismatchNamesParameterAndValue() {
        ProblemDetail body = assertEnvelope(handler.handleTypeMismatch(
                        new MethodArgumentTypeMismatchException("abc", Boolean.class, "failAfter", null, null),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "参数类型不匹配");

        assertThat(body.getDetail()).contains("failAfter").contains("abc");
    }

    @Test
    @DisplayName("缺必填参数 → 400 回参数名，不是 Required request parameter ... is not present")
    void missingParameterNamesParameter() {
        ProblemDetail body = assertEnvelope(handler.handleMissingParameter(
                        new MissingServletRequestParameterException("itemCode", "String"), request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "缺少必需参数");

        assertThat(body.getDetail()).contains("itemCode");
    }

    @Test
    @DisplayName("空 body → 400「缺少请求体」，而且不带控制器方法签名")
    void emptyBodyIs400() {
        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException(
                                "Required request body is missing: public java.lang.String "
                                        + "org.asura.multi.datasource.transaction.controller.X.y(java.lang.String)",
                                NO_BODY),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).isEqualTo("缺少请求体：该接口需要 JSON 请求体");
    }

    @Test
    @DisplayName("坏 JSON → 400「不是合法 JSON」，且砍掉 at [Source: 尾巴")
    void malformedJsonIs400() {
        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException(
                                "Unexpected character 'b' (code 98) at [Source: REDACTED; line: 1, column: 2]",
                                NO_BODY),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).contains("合法 JSON").doesNotContain("[Source");
    }

    @Test
    @DisplayName("字段类型错 → 400 保留字段名，仍砍掉 at [Source: 尾巴")
    void wrongFieldTypeIs400() {
        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException(
                                "Cannot deserialize value of type `int` from String \"abc\" at [Source: REDACTED]",
                                NO_BODY),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).contains("int").doesNotContain("[Source");
    }

    @Test
    @DisplayName("读不出来的异常没有 message 时也不能给空 detail")
    void unreadableWithoutMessageFallsBack() {
        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException((String) null, NO_BODY), request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).contains("不是合法 JSON");
    }

    @Test
    @DisplayName("原始原因被包在 cause 里时，要顺着链找到最内层那句话")
    void unreadableUsesDeepestCause() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "Failed to read request",
                new IllegalStateException("Unexpected character 'b' (code 98) at [Source: REDACTED]"),
                NO_BODY);

        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(e, request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).contains("合法 JSON").doesNotContain("[Source")
                .doesNotContain("Failed to read request");
    }

    @Test
    @DisplayName("未知路径 → 404「接口不存在」，detail 用方法 + 路径指回去")
    void unknownPathIs404() {
        ProblemDetail body = assertEnvelope(handler.handleNoResource(
                        new NoResourceFoundException(HttpMethod.GET, "api/nope", PATH), request("GET", PATH)),
                HttpStatus.NOT_FOUND, "接口不存在");

        assertThat(body.getDetail()).contains("GET").contains(PATH);
    }

    @Test
    @DisplayName("关掉静态资源映射后走 NoHandlerFoundException，效果同上")
    void noHandlerIs404() {
        ProblemDetail body = assertEnvelope(handler.handleNoHandler(
                        new NoHandlerFoundException("GET", PATH, new HttpHeaders()), request("GET", PATH)),
                HttpStatus.NOT_FOUND, "接口不存在");

        assertThat(body.getDetail()).contains("GET").contains(PATH);
    }

    @Test
    @DisplayName("方法写错 → 405，并列出支持的方法")
    void methodNotSupportedIs405() {
        ProblemDetail body = assertEnvelope(handler.handleMethodNotSupported(
                        new HttpRequestMethodNotSupportedException("PUT", List.of("POST", "GET")),
                        request("PUT", PATH)),
                HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持");

        assertThat(body.getDetail()).contains("GET/POST").contains("PUT");
        assertThat(body.getProperties()).containsEntry("supported", List.of("GET", "POST"));
    }

    @Test
    @DisplayName("框架没给出可用方法时，405 的 detail 也不能是 null 拼接出来的怪句子")
    void methodNotSupportedWithoutSupportedList() {
        ProblemDetail body = assertEnvelope(handler.handleMethodNotSupported(
                        new HttpRequestMethodNotSupportedException("PUT"), request("PUT", PATH)),
                HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持");

        assertThat(body.getDetail()).isEqualTo("该接口不支持 PUT 方法");
        assertThat(body.getProperties()).containsEntry("supported", List.of());
    }

    @Test
    @DisplayName("Content-Type 不对 → 415，说清只收什么（原来落到 /error 带堆栈）")
    void unsupportedMediaTypeIs415() {
        ProblemDetail body = assertEnvelope(handler.handleMediaTypeNotSupported(
                        new HttpMediaTypeNotSupportedException(
                                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                        request("POST", PATH)),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求体类型不支持");

        assertThat(body.getDetail()).contains("application/json").contains("text/plain");
        assertThat(body.getProperties()).containsEntry("supported", List.of("application/json"));
    }

    @Test
    @DisplayName("Content-Type 为 null 时 415 也要能说话")
    void unsupportedMediaTypeWithoutContentType() {
        ProblemDetail body = assertEnvelope(handler.handleMediaTypeNotSupported(
                        new HttpMediaTypeNotSupportedException((MediaType) null, List.of(MediaType.APPLICATION_JSON)),
                        request("POST", PATH)),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求体类型不支持");

        assertThat(body.getDetail()).contains("未知类型");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且有 body（原来是 406 + 空 body）")
    void notAcceptableIs406() {
        ProblemDetail body = assertEnvelope(handler.handleNotAcceptable(
                        new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                        request("GET", PATH)),
                HttpStatus.NOT_ACCEPTABLE, "无法产出客户端要求的格式");

        assertThat(body.getDetail()).contains("application/json");
        assertThat(body.getProperties()).containsEntry("producible", List.of("application/json"));
    }

    @Test
    @DisplayName("依赖的库连不上 → 503 可重试，不是 500 让人以为服务有 bug")
    void repositoryUnavailableIs503() {
        ProblemDetail body = assertEnvelope(handler.handleRepositoryUnavailable(
                        new DataAccessResourceFailureException(
                                "Timed out while waiting for a server that matches WritableServerSelector"),
                        request("POST", PATH)),
                HttpStatus.SERVICE_UNAVAILABLE, "依赖的数据库暂时不可用");

        assertThat(body.getDetail()).contains("已回滚").contains("稍后重试")
                .doesNotContain("WritableServerSelector");
    }

    @Test
    @DisplayName("兜底的 500 只回中文话术，不带异常原文")
    void unexpectedIs500WithoutDetails() {
        ProblemDetail body = assertEnvelope(handler.handleUnexpected(
                        new RuntimeException("NullPointerException at OrderService.java:88"), request("POST", PATH)),
                HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误");

        assertThat(body.getDetail()).isEqualTo("请稍后重试");
    }

    @Test
    @DisplayName("完整性错误的 cause 只有空白时也兜底")
    void integrityViolationWithBlankCauseMessageFallsBack() {
        ProblemDetail body = assertEnvelope(handler.handleIntegrity(
                        new DataIntegrityViolationException("insert failed", new RuntimeException("   ")),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "数据不满足约束");

        assertThat(body.getDetail()).isEqualTo("数据不满足约束");
    }

    @Test
    @DisplayName("ErrorResponse 的状态码不是标准状态时，标题与状态码都保持原样")
    void errorResponseWithUnresolvableStatusKeepsItsTitle() {
        ProblemDetail original = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(999), "自定义");
        original.setTitle("自定义");

        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(new FakeError(original), request("GET", PATH));

        assertThat(res.getStatusCode().value()).isEqualTo(999);
        assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(res.getBody().getTitle()).isEqualTo("自定义");
        assertThat(res.getBody().getInstance()).hasToString(PATH);
    }

    @Test
    @DisplayName("ErrorResponse 已经带着中文标题时不再改写")
    void errorResponseWithChineseTitleIsLeftAlone() {
        ProblemDetail original = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, "请求太多");
        original.setTitle("请求太多");

        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(new FakeError(original), request("GET", PATH));

        assertThat(res.getBody().getTitle()).isEqualTo("请求太多");
    }

    @Test
    @DisplayName("ErrorResponse 已经带着 instance 时不覆盖成当前路径")
    void errorResponseKeepsItsOwnInstance() {
        ProblemDetail original = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "服务不可用");
        original.setInstance(URI.create("/original/path"));

        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(new FakeError(original), request("GET", PATH));

        assertThat(res.getBody().getInstance()).hasToString("/original/path");
    }

    @Test
    @DisplayName("没有 request 时不给 ErrorResponse 补 instance，也不抛 NPE")
    void errorResponseWithoutRequestLeavesInstanceAlone() {
        ProblemDetail original = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "服务不可用");

        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(new FakeError(original), null);

        assertThat(res.getBody().getInstance()).isNull();
    }

    @Test
    @DisplayName("没有 request 时兜底 500 照样能造出信封，instance 留空")
    void unexpectedWithoutRequestStillBuildsAnEnvelope() {
        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(new RuntimeException("boom"), null);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(res.getBody().getTitle()).isEqualTo("服务器内部错误");
        assertThat(res.getBody().getInstance()).isNull();
    }

    @Test
    @DisplayName("cause 链自引用时不会死循环，取到的那句话照常回")
    void readableReasonStopsOnSelfReferencingCause() {
        RuntimeException selfReferencing = new RuntimeException("自我引用") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException("读取失败", selfReferencing, NO_BODY),
                        request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).contains("自我引用");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "JSON parse error: Unexpected character ('b' (code 98))",
            "JSON parse error: Unexpected end-of-input"})
    @DisplayName("两种 JSON 语法错都回同一句人话")
    void everyJsonSyntaxPhraseIsRecognised(String message) {
        ProblemDetail body = assertEnvelope(handler.handleUnreadableBody(
                        new HttpMessageNotReadableException(message, NO_BODY), request("POST", PATH)),
                HttpStatus.BAD_REQUEST, "请求体无法解析");

        assertThat(body.getDetail()).isEqualTo("请求体不是合法 JSON，请检查引号、括号与逗号");
    }

    @Test
    @DisplayName("已经是 ErrorResponse 的异常保留状态码，但英文标题换中文、补齐 instance")
    void errorResponseKeepsStatusButTranslatesTitle() {
        ResponseEntity<ProblemDetail> res = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE), request("POST", PATH));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(res.getBody().getTitle()).isEqualTo("服务不可用");
        assertThat(res.getBody().getInstance()).hasToString(PATH);
    }

    /** 一个状态码可能不是标准 HTTP 状态的错误响应，用来走「解析不出中文标题」的分支。 */
    private static final class FakeError extends RuntimeException implements ErrorResponse {

        private final ProblemDetail body;

        private FakeError(ProblemDetail body) {
            super("假错误");
            this.body = body;
        }

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatusCode.valueOf(body.getStatus());
        }

        @Override
        public ProblemDetail getBody() {
            return body;
        }
    }
}
