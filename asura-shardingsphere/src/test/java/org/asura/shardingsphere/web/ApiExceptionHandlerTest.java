package org.asura.shardingsphere.web;

import java.net.URI;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.asura.shardingsphere.exception.ApiException;
import org.asura.shardingsphere.exception.ConflictException;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 错误出口的逐条分支。
 *
 * <p>{@code WebApiTest} 走的是真实 MVC 流程，只覆盖"最常见的那一条"；这里直接调 handler，
 * 把框架版本差异、空 message、cause 链这类分支钉住。每条都断言<b>状态码 + 中文标题 + type/instance</b>：
 * 原来只断状态码，于是"标题是英文 {@code Not Found}""{@code type} 是 null"这类问题测不出来。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();
    private final HttpServletRequest request = request("/api/orders");

    // ---------- 业务异常 ----------

    @Test
    void businessExceptionsGetChineseTitlesInsteadOfReasonPhrases() {
        ProblemDetail notFound = body(handler.handleApiException(new ResourceNotFoundException("订单不存在：9"), request));
        ProblemDetail conflict = body(handler.handleApiException(new ConflictException("已支付订单不能取消：SO-5"), request));

        assertThat(notFound.getStatus()).isEqualTo(404);
        assertThat(notFound.getTitle()).isEqualTo("资源不存在");
        assertThat(notFound.getDetail()).isEqualTo("订单不存在：9");
        assertThat(conflict.getStatus()).isEqualTo(409);
        assertThat(conflict.getTitle()).isEqualTo("资源状态冲突");
    }

    @Test
    void everyProblemCarriesExplicitTypeAndInstance() {
        ProblemDetail problem = body(handler.handleApiException(new ResourceNotFoundException("客户不存在：9"), request));

        assertThat(problem.getType()).hasToString("about:blank");
        assertThat(problem.getInstance()).hasToString("/api/orders");
    }

    @Test
    void errorResponsesAreAlwaysProblemJson() {
        ResponseEntity<ProblemDetail> response =
                handler.handleIllegalArgument(new IllegalArgumentException("页码与每页条数都必须为正"), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void illegalArgumentKeepsItsOwnMessage() {
        ProblemDetail problem = body(handler.handleIllegalArgument(
                new IllegalArgumentException("页码与每页条数都必须为正"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("页码与每页条数都必须为正");
    }

    // ---------- 分片特有的两个 500 -> 400 ----------

    @Test
    void shardingDatabaseRouteMissIsClientError() {
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(
                "### Error querying database.",
                new IllegalStateException("No sharding database route info, available: [ds_0, ds_1], "
                        + "sharding condition values: t_order.user_id = -1")), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("分片键没有落点");
        assertThat(problem.getDetail()).contains("正整数");
    }

    @Test
    void shardingTableRouteMissIsClientError() {
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(
                "No sharding table route info, available: [t_order_0, t_order_1]"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("分片键没有落点");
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
    void integrityViolationWithoutAnyMessageStillHasADetail() {
        ProblemDetail problem = body(handler.handleIntegrity(new DataIntegrityViolationException(""), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("数据不满足约束");
        assertThat(problem.getDetail()).isEqualTo("数据不满足约束");
    }

    @Test
    void duplicateKeyIs409BecauseAnotherNumberWouldWork() {
        ProblemDetail problem = body(handler.handleDuplicateKey(
                new DuplicateKeyException("Duplicate entry 'SO-1' for key 'uk_t_order_order_no'"), request));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("数据已存在");
    }

    // ---------- 400 家族 ----------

    @Test
    void typeMismatchNamesTheParameter() {
        MethodArgumentTypeMismatchException e =
                new MethodArgumentTypeMismatchException("abc", Long.class, "userId", methodParameter(), null);

        ProblemDetail problem = body(handler.handleTypeMismatch(e, request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("参数类型不正确");
        assertThat(problem.getDetail()).isEqualTo("参数 userId 的值 abc 无法解析为 Long");
    }

    @Test
    void typeMismatchWithoutResolvableTypeStillAnswers400() {
        MethodArgumentTypeMismatchException e =
                new MethodArgumentTypeMismatchException("abc", null, "userId", methodParameter(), null);

        assertThat(body(handler.handleTypeMismatch(e, request)).getDetail()).contains("未知类型");
    }

    @Test
    void missingParameterNamesTheParameterAndItsType() {
        ProblemDetail problem = body(handler.handleMissingParameter(
                new MissingServletRequestParameterException("userId", "Long"), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("缺少必要参数：userId（Long）");
    }

    @Test
    void unreadableBodyDropsTheJacksonSourcePosition() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "JSON parse error: Unexpected character ('}' (code 125)): expected a value",
                new IllegalArgumentException("bad token at [Source: (String)\"{\\\"a\\\":}\"; line: 1]"),
                null), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，请检查引号、括号与逗号");
    }

    /** {@code at [Source:} 就在整条消息的第 0 位时没有可裁的前缀，别把整条消息裁成空串。 */
    @Test
    void sourcePositionAtTheVeryStartIsNotTrimmedToNothing() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                " at [Source: (byte[])\"{\"; line: 1, column: 2]",
                new IllegalArgumentException("boom"), null), request));

        assertThat(problem.getDetail())
                .startsWith("请求体字段类型与接口定义不一致：")
                .contains("at [Source:", "line: 1");
    }

    @Test
    void missingBodyIsExplainedWithoutTheControllerSignature() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(
                "Required request body is missing: public org.springframework.http.ResponseEntity "
                        + "org.asura.shardingsphere.web.OrderController.place("
                        + "org.asura.shardingsphere.web.dto.CreateOrderRequest)", null), request));

        assertThat(problem.getDetail()).isEqualTo("缺少请求体：该接口需要 JSON 请求体");
        assertThat(problem.getDetail()).doesNotContain("org.springframework", "org.asura");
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
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException("", null), request));

        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，或字段类型与接口定义不一致");
    }

    @Test
    void blankOrMissingCauseMessageDoesNotEraseTheOuterOne() {
        ProblemDetail blank = body(handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException("   "), null), request));
        ProblemDetail absent = body(handler.handleUnreadableBody(
                new HttpMessageNotReadableException("请求体为空", new IllegalStateException((String) null), null), request));

        assertThat(blank.getDetail()).contains("请求体为空");
        assertThat(absent.getDetail()).contains("请求体为空");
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
                new NoHandlerFoundException("TRACE", "http://localhost:8111/api/nope", null), request));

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
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                request));

        assertThat(problem.getStatus()).isEqualTo(415);
        assertThat(problem.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(problem.getDetail()).isEqualTo("请求体只接受 application/json，收到 text/plain");
        // 机器可读的 accepted 列表要带上，客户端据此改 Content-Type，不用去解析中文 detail
        assertThat(problem.getProperties()).containsEntry("supported", List.of("application/json"));
    }

    @Test
    void unsupportedMediaTypeWithoutContentTypeStillAnswers() {
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException((MediaType) null, List.of(MediaType.APPLICATION_JSON)),
                request));

        assertThat(problem.getDetail()).contains("未知类型");
    }

    @Test
    void notAcceptableSaysWhatItProduces() {
        ProblemDetail problem = body(handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)), request));

        assertThat(problem.getStatus()).isEqualTo(406);
        assertThat(problem.getDetail()).isEqualTo("Accept 指定的类型无法产出，本接口只能产出 application/json");
        assertThat(problem.getProperties()).containsEntry("producible", List.of("application/json"));
    }

    // ---------- 校验失败 ----------

    @Test
    void invalidBodyListsEveryFieldOnceInNameOrder() {
        FieldError userId = new FieldError("CreateOrderRequest", "userId", 0, false, null, null, "userId 必须为正数");
        FieldError orderNo = new FieldError("CreateOrderRequest", "orderNo", "", false, null, null, "orderNo 不能为空");
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of(userId, orderNo, userId));

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("orderNo orderNo 不能为空");
        assertThat(problem.getProperties()).containsKey("errors");
    }

    @Test
    void invalidBodyWithoutFieldErrorsStillHasADetail() {
        BindingResult binding = mock(BindingResult.class);
        when(binding.getFieldErrors()).thenReturn(List.of());

        ProblemDetail problem = body(handler.handleInvalidBody(
                new MethodArgumentNotValidException(methodParameter(), binding), request));

        assertThat(problem.getDetail()).isEqualTo("请求参数校验失败");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    // ---------- 兜底 ----------

    @Test
    void unexpectedErrorResponseKeepsItsOwnStatusButGetsAChineseTitle() {
        ResponseEntity<ProblemDetail> response =
                handler.handleUnexpected(new ErrorResponseException(HttpStatus.TOO_MANY_REQUESTS), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(body(response).getTitle()).isEqualTo("请求过于频繁");
        assertThat(body(response).getType()).hasToString("about:blank");
        // instance 只为缺失时兜底：填成请求 URI，别让客户端拿到 null
        assertThat(body(response).getInstance()).hasToString("/api/orders");
    }

    @Test
    void errorResponseThatAlreadyHasTitleTypeAndInstanceIsLeftAlone() {
        ErrorResponseException exception = new ErrorResponseException(HttpStatus.BAD_REQUEST);
        exception.getBody().setTitle("库存不足");
        exception.getBody().setType(URI.create("https://example.com/problems/stock"));
        exception.getBody().setInstance(URI.create("/api/orders/1/cancel"));

        ProblemDetail problem = body(handler.handleUnexpected(exception, request));

        // 三个字段都已经由抛异常的人写好了，兜底只负责缺的那部分，不许覆盖
        assertThat(problem.getTitle()).isEqualTo("库存不足");
        assertThat(problem.getType()).hasToString("https://example.com/problems/stock");
        assertThat(problem.getInstance()).hasToString("/api/orders/1/cancel");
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
            return new MethodParameter(OrderController.class.getDeclaredMethod("listByUser", Long.class), 0);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 只为遍历状态码造一个业务异常。 */
    private static final class ApiProbe extends ApiException {
        private ApiProbe(HttpStatus status) {
            super(status, "探针：" + status.value() + " 中文标题");
        }
    }
}