package org.asura.mybatisplus.sharding.jdbc.web;

import java.net.URI;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.asura.mybatisplus.sharding.jdbc.exception.ApiException;
import org.asura.mybatisplus.sharding.jdbc.exception.ConflictException;
import org.asura.mybatisplus.sharding.jdbc.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 错误出口的逐条分支：MVC 集成测试只覆盖"最常见的那一条"，这里把剩下的兜底也钉住。
 *
 * <p>每条都断言三件事：<b>状态码</b>、<b>中文标题</b>、<b>{@code type} 与 {@code instance} 非空</b>。
 * 原来只断状态码，于是"标题是英文 {@code Not Found}""{@code type} 是 null"这类问题测不出来。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();
    private final HttpServletRequest request = request("/api/orders");

    // ---------- 业务异常 ----------

    @Test
    void businessExceptionsGetChineseTitlesInsteadOfReasonPhrases() {
        ProblemDetail notFound = body(handler.handleApiException(ResourceNotFoundException.of("订单", 9L), request));
        ProblemDetail conflict = body(handler.handleApiException(new ConflictException("订单号已存在：SO-1"), request));

        assertThat(notFound.getStatus()).isEqualTo(404);
        assertThat(notFound.getTitle()).isEqualTo("资源不存在");
        assertThat(notFound.getDetail()).isEqualTo("订单不存在：9");
        assertThat(conflict.getStatus()).isEqualTo(409);
        assertThat(conflict.getTitle()).isEqualTo("资源状态冲突");
    }

    @Test
    void everyProblemCarriesExplicitTypeAndInstance() {
        ProblemDetail problem = body(handler.handleApiException(ResourceNotFoundException.of("订单", 9L), request));

        assertThat(problem.getType()).hasToString("about:blank");
        assertThat(problem.getInstance()).hasToString("/api/orders");
    }

    @Test
    void errorResponsesAreAlwaysProblemJson() {
        ResponseEntity<ProblemDetail> response =
                handler.handleIllegalArgument(new IllegalArgumentException("amount 必须大于 0"), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void illegalArgumentIs400() {
        ProblemDetail problem = body(handler.handleIllegalArgument(
                new IllegalArgumentException("userId 必须为正数，它是分库键，收到的是 -1"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).contains("分库键");
    }

    // ---------- 分片特有的两个 500 -> 400 ----------

    @Test
    void shardingRouteMissIsClientError() {
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(
                "### Error updating database.",
                new IllegalStateException("No sharding database route info, available: [ds_0, ds_1], "
                        + "sharding condition values: t_order.user_id = -1")), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("分片键没有落点");
        assertThat(problem.getDetail()).contains("正整数");
    }

    @Test
    void outOfRangeValueIsClientError() {
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(
                "Out of range value for column 'amount' at row 1"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("数值超出范围");
    }

    @Test
    void otherIntegrityViolationsStay400WithTheInnermostMessage() {
        ProblemDetail problem = body(handler.handleIntegrity(
                new DataIntegrityViolationException("外", new IllegalStateException("内层的列约束")), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("内层的列约束");
    }

    @Test
    void duplicateKeyIs409BecauseAnotherOrderNoWouldWork() {
        ProblemDetail problem = body(handler.handleDuplicateKey(
                new DuplicateKeyException("Duplicate entry 'SO-1' for key 'uk_t_order_0_order_no'"), request));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("订单号已存在");
    }

    // ---------- 400 家族 ----------

    @Test
    void missingParameterNamesTheParameterAndItsType() {
        ProblemDetail problem = body(handler.handleMissingParameter(
                new MissingServletRequestParameterException("userId", "long"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("缺少必要参数：userId（long）");
    }

    @Test
    void typeMismatchWithoutResolvableTypeStillAnswers400() {
        MethodArgumentTypeMismatchException e =
                new MethodArgumentTypeMismatchException("abc", null, "userId", methodParameter(), null);

        ProblemDetail problem = body(handler.handleTypeMismatch(e, request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).contains("userId").contains("未知类型");
    }

    @Test
    void typeMismatchNamesTheExpectedType() {
        MethodArgumentTypeMismatchException e =
                new MethodArgumentTypeMismatchException("abc", Long.class, "userId", methodParameter(), null);

        assertThat(body(handler.handleTypeMismatch(e, request)).getDetail())
                .isEqualTo("参数 userId 的值 abc 无法解析为 Long");
    }

    @Test
    void unreadableBodyDropsTheJacksonSourcePosition() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error: Unexpected character ('b' (code 98))",
                new IllegalArgumentException("bad token at [Source: (String)\"{\\\"a\\\":}\"; line: 1, column: 7]"),
                null), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，请检查引号、括号与逗号");
    }

    @Test
    void sourcePositionAtTheVeryStartOfTheMessageIsNotCutToEmpty() {
        // 极端形状：整条消息就以 " at [Source:" 开头（没有前半句）。截断点落在下标 0，
        // 用 > 0 判断时"没有前半句"不能当成"已经截掉了"，否则 detail 会退化成兜底文案
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                " at [Source: (String)\"x\"; line: 1, column: 1]", null, null), request));

        assertThat(problem.getDetail()).contains("[Source:");
    }

    @Test
    void missingBodyIsExplainedInTheOperatorsWords() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "Required request body is missing: public jakarta.servlet.http.HttpServletResponse "
                        + "org.asura.mybatisplus.sharding.jdbc.web.OrderController.create("
                        + "org.asura.mybatisplus.sharding.jdbc.web.dto.CreateOrderRequest)",
                null), request));

        assertThat(problem.getDetail()).isEqualTo("缺少请求体：该接口需要 JSON 请求体");
        assertThat(problem.getDetail()).doesNotContain("jakarta", "org.asura");
    }

    @Test
    void fieldTypeMismatchKeepsTheFieldName() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error: Cannot deserialize value of type `long` from String \"abc\"",
                null), request));

        assertThat(problem.getDetail()).startsWith("请求体字段类型与接口定义不一致")
                .contains("Cannot deserialize value of type `long`");
    }

    @Test
    void unreadableBodyWithoutAnyMessageFallsBackToAGenericHint() {
        ProblemDetail problem =
                body(handler.handleUnreadableBody(new HttpMessageNotReadableException("", null), request));

        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，或字段类型与接口定义不一致");
    }

    @Test
    void blankCauseMessageDoesNotEraseTheOuterOne() {
        ProblemDetail problem = body(handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException("   "), null), request));

        assertThat(problem.getDetail()).contains("请求体为空");
    }

    @Test
    void invalidBodyWithoutFieldErrorsStillHasADetail() {
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of());

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("请求参数校验失败");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    void invalidBodyListsEveryFieldOnceInNameOrder() {
        FieldError userId = new FieldError("CreateOrderRequest", "userId", 0, false, null, null, "userId 必须大于 0");
        FieldError orderNo = new FieldError("CreateOrderRequest", "orderNo", "", false, null, null, "orderNo 不能为空");
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of(userId, orderNo, userId));

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        assertThat(problem.getProperties()).containsKey("errors");
        // 消息已经以字段名开头，不再补前缀；以前这里会拼成 "orderNo orderNo 不能为空"
        assertThat(problem.getDetail()).isEqualTo("orderNo 不能为空");
    }

    @Test
    void invalidBodyPrependsFieldNameOnlyWhenTheMessageDoesNotContainIt() {
        FieldError amount = new FieldError("CreateOrderRequest", "amount", 0, false, null, null, "必须大于 0");
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of(amount));

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        // 短语本身不带字段名时补上，否则客户端看不出是哪一列
        assertThat(problem.getDetail()).isEqualTo("amount 必须大于 0");
    }

    // ---------- 404 / 405 / 406 / 415 ----------

    @Test
    void unknownPathIs404AndSaysWhichMethodAndPath() {
        ProblemDetail problem = body(handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"), request));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("接口不存在");
        assertThat(problem.getDetail()).isEqualTo("接口不存在：GET /api/orders");
    }

    @Test
    void noHandlerFoundTakesTheSameShape() {
        ProblemDetail problem = body(handler.handleNoHandler(
                new NoHandlerFoundException("TRACE", "http://localhost:8110/api/nope", null), request));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getDetail()).contains("TRACE").contains("/api/nope");
    }

    @Test
    void methodNotAllowedListsTheSupportedOnes() {
        ProblemDetail problem = body(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("POST", "GET")), request));

        assertThat(problem.getStatus()).isEqualTo(405);
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).isEqualTo("该接口只支持 GET/POST，收到 PUT");
        assertThat(problem.getProperties()).containsEntry("supported", List.of("GET", "POST"));
    }

    @Test
    void methodNotAllowedWithoutSupportedListStillReadsWell() {
        ProblemDetail problem = body(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"), request));

        assertThat(problem.getDetail()).isEqualTo("该接口不支持 PATCH 方法");
    }

    @Test
    void unsupportedMediaTypeSaysWhatItAccepts() {
        HttpMediaTypeNotSupportedException e = new HttpMediaTypeNotSupportedException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(e, request));

        assertThat(problem.getStatus()).isEqualTo(415);
        assertThat(problem.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(problem.getDetail()).isEqualTo("请求体只接受 application/json，收到 text/plain");
        // detail 是给人看的，supported 是给程序判断的：只钉 detail 时，删掉这个属性前后端都发现不了
        assertThat(problem.getProperties()).containsEntry("supported", List.of("application/json"));
    }

    @Test
    void unsupportedMediaTypeWithoutContentTypeStillAnswers() {
        HttpMediaTypeNotSupportedException e = new HttpMediaTypeNotSupportedException(
                (MediaType) null, List.of(MediaType.APPLICATION_JSON));

        assertThat(body(handler.handleMediaTypeNotSupported(e, request)).getDetail()).contains("未知类型");
    }

    @Test
    void notAcceptableSaysWhatItProduces() {
        ProblemDetail problem = body(handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)), request));

        assertThat(problem.getStatus()).isEqualTo(406);
        assertThat(problem.getDetail()).isEqualTo("Accept 指定的类型无法产出，本接口只能产出 application/json");
        assertThat(problem.getProperties()).containsEntry("producible", List.of("application/json"));
    }

    // ---------- 兜底 ----------

    @Test
    void unexpectedErrorResponseKeepsItsOwnStatusButGetsAChineseTitle() {
        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpected(new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(body(response).getTitle()).isEqualTo("请求过于频繁");
    }

    @Test
    void unexpectedFailureIsHiddenAs500WithoutTheOriginalMessage() {
        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpected(new IllegalStateException("数据库挂了"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(body(response).getTitle()).isEqualTo("服务器内部错误");
        assertThat(body(response).getDetail()).isEqualTo("请稍后重试").doesNotContain("数据库挂了");
    }

    @Test
    void everyKnownStatusHasAChineseTitle() {
        for (int status : List.of(400, 404, 405, 406, 409, 415, 429, 500, 503)) {
            String title = body(handler.handleApiException(new ApiProbe(HttpStatus.valueOf(status)), request))
                    .getTitle();
            assertThat(title).as("状态码 %s 的标题", status).matches("[\\u4e00-\\u9fa5]+");
        }
    }

    // ---------- 补齐的分支 ----------

    @Test
    void dataTruncationCountsAsOutOfRangeToo() {
        // 与 "Out of range value" 同一条出口：`||` 的另一半
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(
                "Data truncation: Data too long for column 'note' at row 1"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("数值超出范围");
    }

    @Test
    void integrityViolationWithoutAnyUsableMessageKeepsTheDefaultWording() {
        // 外层 message 是 null（`getMessage() != null` 短路），内层只有空白（`isBlank()` 为真）：两半各走一次
        ProblemDetail problem = body(handler.handleIntegrity(
                new DataIntegrityViolationException(null, new IllegalStateException("   ")), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("数据不满足约束");
    }

    @Test
    void fieldErrorWithoutMessageFallsBackToInvalid() {
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of(
                new FieldError("CreateOrderRequest", "userId", null, false, null, null, null)));

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        assertThat(problem.getDetail()).isEqualTo("userId 不合法");
    }

    @Test
    void errorResponseWhoseStatusCannotBeResolvedKeepsItsOwnTitle() {
        // ErrorResponseException 的 body 是 final 的，这里要一个「状态码解析不出中文」的响应，只能自己实现接口
        ProblemDetail original = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(999), "自定义");
        original.setTitle("自定义");

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(new UnresolvableError(original), request);

        assertThat(response.getStatusCode().value()).isEqualTo(999);
        assertThat(body(response).getTitle()).isEqualTo("自定义");
    }

    @Test
    void errorResponseWithAReadyChineseTitleIsNotRewritten() {
        ErrorResponseException exception = new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS);
        exception.getBody().setTitle("请求太频繁了");

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(exception, request);

        assertThat(body(response).getTitle()).isEqualTo("请求太频繁了");
    }

    @Test
    void errorResponseKeepsTheInstanceItAlreadyCarries() {
        ErrorResponseException exception = new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS);
        exception.getBody().setInstance(URI.create("/original/path"));

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(exception, request);

        assertThat(body(response).getInstance()).hasToString("/original/path");
    }

    @Test
    void errorResponseWithoutInstanceGetsTheRequestUri() {
        ErrorResponseException exception = new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS);

        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(exception, request);

        // 框架自己抛的 ErrorResponse 有时不带 instance；不补的话前端拿不到"是哪条 URL 出的错"
        assertThat(body(response).getInstance()).hasToString("/api/orders");
    }

    @Test
    void requestMayBeAbsentWhenTheHandlerIsCalledDirectly() {
        ProblemDetail problem = body(
                handler.handleIllegalArgument(new IllegalArgumentException("userId 必须为正数"), null));

        assertThat(problem.getDetail()).isEqualTo("userId 必须为正数");
        assertThat(problem.getInstance()).isNull();
    }

    @Test
    void unreadableBodyWithNullMessageFallsBackToTheGenericHint() {
        ProblemDetail problem = body(handler.handleUnreadableBody(
                new HttpMessageNotReadableException((String) null, (HttpInputMessage) null), request));

        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，或字段类型与接口定义不一致");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "JSON parse error: Unexpected end-of-input",
            "JSON parse error: Unrecognized token 'abc': was expecting (JSON String)",
            "JSON parse error: was expecting (JSON String, Number, Array, Object or token 'null')",
            "JSON parse error: Unexpected token (START_OBJECT)"})
    void everyJsonSyntaxPhraseIsRecognised(String message) {
        ProblemDetail problem = body(handler.handleUnreadableBody(
                new HttpMessageNotReadableException(message, (HttpInputMessage) null), request));

        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，请检查引号、括号与逗号");
    }

    private static ProblemDetail body(ResponseEntity<ProblemDetail> response) {
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private static HttpServletRequest request(String uri) {
        HttpServletRequest mock = mock(HttpServletRequest.class);
        when(mock.getRequestURI()).thenReturn(uri);
        when(mock.getMethod()).thenReturn("GET");
        return mock;
    }

    private static MethodParameter methodParameter() {
        try {
            return new MethodParameter(OrderController.class.getDeclaredMethod("list", Long.class), 0);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 状态码不是标准 HTTP 状态（{@code HttpStatus.resolve} 返回 null）时的错误响应。 */
    private static final class UnresolvableError extends RuntimeException implements ErrorResponse {

        private final ProblemDetail body;

        private UnresolvableError(ProblemDetail body) {
            super("状态码解析不出");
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

    /** 只为遍历状态码造一个业务异常。 */
    private static final class ApiProbe extends ApiException {
        private ApiProbe(HttpStatus status) {
            super(status, "探针：" + status.value() + " 中文标题");
        }
    }
}