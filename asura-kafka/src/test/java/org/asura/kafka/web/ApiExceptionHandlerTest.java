package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.asura.kafka.service.EventTracker;
import org.asura.kafka.service.OrderEventPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 异常到 HTTP 的映射。
 *
 * <p>出口语义必须分开：投递失败是 503（可重试）、请求本身有问题 400（改请求）、
 * 路径写错 404、方法写错 405、Content-Type 不对 415、Accept 满足不了 406，只有服务自身故障才是 500。
 * 全塞 500 会让调用方对"改一下参数就能成功"的请求做无谓重试，日志里也分不清是谁的错。</p>
 *
 * <p>第二轮补的：<b>没被显式接住的 4xx 会落到容器 {@code /error}</b>，回来的既不是 problem+json 也不是中文；
 * 本机还会因为 devtools 把 {@code server.error.include-stacktrace} 设成 always 而把整条堆栈吐给客户端。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/nope");

    private static ProblemDetail body(ResponseEntity<ProblemDetail> response) {
        return response.getBody();
    }

    @Test
    @DisplayName("信封三件套：problem+json + about:blank + instance 指回请求路径")
    void envelopeShape() {
        ResponseEntity<ProblemDetail> response = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "api/nope", "/api/nope"), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(body(response).getType()).isEqualTo(URI.create("about:blank"));
        assertThat(body(response).getInstance()).isEqualTo(URI.create("/api/nope"));
    }

    @Test
    @DisplayName("投递失败 → 503，标题「消息投递失败」，detail 带原始消息")
    void publishFailureIsServiceUnavailable() {
        ProblemDetail problem = body(handler.handlePublishFailure(
                new OrderEventPublishException("等待 Kafka 确认超时"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("消息投递失败");
        assertThat(problem.getDetail()).isEqualTo("等待 Kafka 确认超时");
    }

    @Test
    @DisplayName("字段校验失败 → 400，detail 说第一个错，errors 列出每个字段")
    void validationFailureListsFields() {
        MethodArgumentNotValidException e =
                ValidationErrorSupport.oneFieldError("quantity", "must be greater than or equal to 1");

        ProblemDetail problem = body(handler.handleValidation(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("quantity must be greater than or equal to 1");
        assertThat(problem.getProperties())
                .containsEntry("errors", Map.of("quantity", "must be greater than or equal to 1"));
    }

    @Test
    @DisplayName("校验异常只有全局错误、没有字段错误时 → 400 且不带 errors 属性")
    void validationWithoutFieldErrorsHasNoErrorsProperty() {
        ProblemDetail problem = body(handler.handleValidation(ValidationErrorSupport.globalError("请求不合法"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求不合法");
        assertThat(problem.getProperties()).isNull();
    }

    @Test
    @DisplayName("字段错误没有 message 时用「不合法」兜底，不把 null 拼进 errors")
    void validationFieldWithoutMessageFallsBack() {
        ProblemDetail problem = body(handler.handleValidation(
                ValidationErrorSupport.fieldErrorWithoutMessage("itemName"), request));

        assertThat(problem.getProperties()).containsEntry("errors", Map.of("itemName", "不合法"));
    }

    @Test
    @DisplayName("415 但框架没给出 Content-Type 时写「未知类型」，不拼 null")
    void unsupportedMediaTypeWithoutContentType() {
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException((MediaType) null, List.of(MediaType.APPLICATION_JSON)),
                request));

        assertThat(problem.getDetail()).contains("收到 未知类型").doesNotContain("null");
    }

    @Test
    @DisplayName("ErrorResponse 自带中文标题时不被英文 reason phrase 替换")
    void errorResponseWithOwnTitleKept() {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "订单已存在");
        body.setTitle("业务自己写的标题");

        ProblemDetail problem = body(handler.handleUnexpected(new FakeErrorResponse(body), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("业务自己写的标题");
    }

    @Test
    @DisplayName("非标准状态码（HttpStatus.resolve 为 null）时保留原 body，不改标题")
    void errorResponseWithNonStandardStatus() {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                org.springframework.http.HttpStatusCode.valueOf(999), "自定义");

        ProblemDetail problem = body(handler.handleUnexpected(new FakeErrorResponse(body), request));

        assertThat(problem.getStatus()).isEqualTo(999);
    }

    @Test
    @DisplayName("没有请求上下文时也能造信封，只是不写 instance")
    void envelopeWithoutRequest() {
        ProblemDetail problem = body(handler.handleValidation(
                ValidationErrorSupport.globalError("请求不合法"), null));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getInstance()).isNull();
    }

    @Test
    @DisplayName("JSON 提前结束也归到「不是合法 JSON」")
    void unreadableUnexpectedEnd() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException("Unexpected end-of-input: expected close marker"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        assertThat(body(handler.handleUnreadableBody(e, request)).getDetail()).contains("不是合法 JSON");
    }

    /** 既是异常又是 ErrorResponse 的替身：用来测兜底里的"标题要不要汉化"分支。 */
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

    @Test
    @DisplayName("外层消息是空白时继续找 cause 里的可读原因")
    void blankOuterMessageFallsBackToCause() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "   ", new IllegalStateException("Cannot deserialize at [Source: REDACTED; line: 1]"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadableBody(e, request));

        assertThat(problem.getDetail()).isEqualTo("请求体字段类型与接口定义不一致：Cannot deserialize");
    }

    @Test
    @DisplayName("请求体读不出来（类型不匹配）→ 400，且不暴露 Jackson 的 Source 尾巴")
    void unreadableBodyIsBadRequest() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error: Cannot deserialize value of type `int` from String \"abc\""
                        + " at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); line: 1, column: 41]",
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadableBody(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求体无法解析");
        assertThat(problem.getDetail())
                .startsWith("请求体字段类型与接口定义不一致：")
                .contains("`int`")
                .doesNotContain("at [Source:");
    }

    @Test
    @DisplayName("坏 JSON 语法错 → 400，中文提示检查格式（原来直接把 Jackson 原文回给客户端）")
    void unreadableSyntaxIsChinese() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error",
                new IllegalStateException("Unexpected character ('b' (code 98)): was expecting double-quote"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadableBody(e, request));

        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，请检查引号、括号与逗号");
    }

    @Test
    @DisplayName("空 body → 400，提示缺请求体（不再把控制器方法签名回给客户端）")
    void missingBodyIsChinese() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "Required request body is missing: public org.asura.kafka.domain.OrderEvent "
                        + "org.asura.kafka.web.OrderEventController.publish(...)",
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handler.handleUnreadableBody(e, request));

        assertThat(problem.getDetail())
                .isEqualTo("缺少请求体：该接口需要 JSON 请求体")
                .doesNotContain("OrderEventController");
    }

    @Test
    @DisplayName("请求体连消息都没有 → 400，detail 给兜底文案而不是 null")
    void unreadableBodyWithoutMessageFallsBack() {
        ProblemDetail problem = body(handler.handleUnreadableBody(new HttpMessageNotReadableException(null, null), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求体不是合法 JSON，或字段类型与接口定义不一致");
    }

    @Test
    @DisplayName("路径写错 → 404（不是 500），detail 说明方法 + 路径（原来只回半截 api/nope）")
    void unknownPathIsNotFound() {
        NoResourceFoundException e = new NoResourceFoundException(HttpMethod.GET, "api/nope", "/api/nope");

        ProblemDetail problem = body(handler.handleNotFound(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("接口不存在");
        assertThat(problem.getDetail()).isEqualTo("接口不存在：GET /api/nope");
    }

    @Test
    @DisplayName("NoHandlerFoundException 同样是 404")
    void noHandlerIsNotFound() {
        ProblemDetail problem = body(handler.handleNoHandler(
                new NoHandlerFoundException("GET", "/api/nope", new HttpHeaders()), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getDetail()).contains("/api/nope");
    }

    @Test
    @DisplayName("方法写错 → 405，detail 列出支持的方法（supported 可机读）")
    void wrongMethodIsNotAllowed() {
        ProblemDetail problem = body(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).isEqualTo("该接口只支持 GET/POST，收到 PUT");
        assertThat(problem.getProperties()).containsEntry("supported", List.of("GET", "POST"));
    }

    @Test
    @DisplayName("405 且框架给不出支持列表：也要有可读文案")
    void wrongMethodWithoutSupportedList() {
        ProblemDetail problem = body(handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"), request));

        assertThat(problem.getDetail()).isEqualTo("该接口不支持 PATCH 方法");
        assertThat(problem.getProperties()).containsEntry("supported", List.of());
    }

    @Test
    @DisplayName("Content-Type 不对 → 415（原来落到 /error，body 里带整条堆栈）")
    void unsupportedMediaType() {
        ProblemDetail problem = body(handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(
                        MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(problem.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(problem.getDetail()).contains("application/json").contains("text/plain");
        assertThat(problem.getProperties()).containsKey("supported");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406（原来 body 是空的）")
    void notAcceptable() {
        ProblemDetail problem = body(handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE.value());
        assertThat(problem.getTitle()).isEqualTo("无法产出客户端要求的格式");
        assertThat(problem.getDetail()).contains("application/json");
        assertThat(problem.getProperties()).containsKey("producible");
    }

    @Test
    @DisplayName("参数类型不对（?page=abc）→ 400 回参数名与原值")
    void argumentTypeMismatch() {
        ProblemDetail problem = body(handler.handleTypeMismatch(new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "page", null, new NumberFormatException("For input string: \"abc\"")), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数类型不匹配");
        assertThat(problem.getDetail()).contains("page").contains("abc");
    }

    @Test
    @DisplayName("缺必填参数 → 400 回参数名")
    void missingParameter() {
        ProblemDetail problem = body(handler.handleMissingParameter(
                new MissingServletRequestParameterException("orderId", "String"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("orderId");
    }

    @Test
    @DisplayName("兜底 → 500，detail 不泄露内部异常文本，标题是中文")
    void unexpectedIsInternalErrorWithoutLeak() {
        ProblemDetail problem = body(handler.handleUnexpected(new IllegalStateException("数据库密码在堆栈里"), request));

        assertThat(problem.getTitle()).isEqualTo("服务器内部错误");
        assertThat(problem.getDetail()).isEqualTo("请稍后重试").doesNotContain("数据库密码");
    }

    @Test
    @DisplayName("已经是 ErrorResponse 的异常（如 ResponseStatusException）保留自己的状态码，英文标题换中文")
    void errorResponseKeepsItsOwnStatus() {
        ProblemDetail problem = body(handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.CONFLICT, "订单已存在"), request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("资源状态冲突");
        assertThat(problem.getDetail()).isEqualTo("订单已存在");
    }

    @Test
    @DisplayName("事件对象按 record 语义比较（供 tracker 断言用）")
    void orderEventEquality() {
        OrderEvent a = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));
        OrderEvent b = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));

        assertThat(a).isEqualTo(b);
        assertThat(a).isNotEqualTo(new OrderEvent("o-2", "键盘", 1, new BigDecimal("1.00")));
    }

    @Test
    @DisplayName("走到 MVC 层：quantity 传字符串是 400（修前是 500），并带上字段级 errors")
    void typeMismatchOverMvcIsBadRequest() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new OrderEventController(mock(OrderEventPublisher.class), mock(EventTracker.class)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new JacksonJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"itemName\":\"键盘\",\"quantity\":\"abc\",\"amount\":9.9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"))
                .andExpect(jsonPath("$.instance").value("/api/order-events"));
    }

    @Test
    @DisplayName("拼错字段名 → 400 点名那个字段（改造前 fail-on-unknown-properties 没开，直接 202 静默吞掉）")
    void unknownFieldIsNamedOverMvc() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new OrderEventController(mock(OrderEventPublisher.class), mock(EventTracker.class)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        // standalone 里没有 Boot 的 spring.jackson.deserialization 配置，必须显式打开才能复现
                        // 线上行为；用 Jackson 3 的转换器，抛的正是线上那种
                        // tools.jackson.databind.exc.UnrecognizedPropertyException
                        new JacksonJsonHttpMessageConverter(
                                tools.jackson.databind.json.JsonMapper.builder()
                                        .enable(tools.jackson.databind.DeserializationFeature
                                                .FAIL_ON_UNKNOWN_PROPERTIES)
                                        .build()))
                .build();

        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"itemNam\":\"键盘\",\"quantity\":1,\"amount\":9.9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"))
                // field 的平铺依赖 Boot 给 ProblemDetail 注册的 mixin，standalone 里没有（会落在 properties 下），
                // 所以这里只钉 detail；field 由 ApiErrorSemanticsIT 在真端口上验
                .andExpect(jsonPath("$.detail").value("请求体包含未知字段：itemNam，请检查字段拼写"));
    }

    @Test
    @DisplayName("真跑一遍 Jackson 解析：未知字段除了改 detail，还要平铺 field 属性")
    void unknownFieldSetsFieldProperty() {
        Throwable jackson = org.assertj.core.api.Assertions.catchThrowable(() ->
                tools.jackson.databind.json.JsonMapper.builder()
                        .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                        .build()
                        .readValue("{\"itemNam\":\"键盘\",\"quantity\":1,\"amount\":9.9}", OrderEvent.class));
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error", jackson, new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handlerFor().handleUnreadableBody(e, request));

        assertThat(problem.getDetail()).isEqualTo("请求体包含未知字段：itemNam，请检查字段拼写");
        // 前端要靠这个属性标红输入框；只改 detail 的话它能看见提示、找不到是哪个框
        assertThat(problem.getProperties()).containsEntry("field", "itemNam");
    }

    @Test
    @DisplayName("消息本身就以「 at [Source」开头时原样保留，不能砍成空串")
    void messageStartingAtSourceMarkerIsKept() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "boom", new IllegalArgumentException(" at [Source: (String)\"{}\"; line: 1, column: 1]"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handlerFor().handleUnreadableBody(e, request));

        // `sourceAt > 0` 写成 `>= 0` 会 substring(0, 0) 得到空串，再落进 isBlank 分支变成通用兜底
        assertThat(problem.getDetail()).contains("at [Source");
    }

    @Test
    @DisplayName("cause 链上没有未识别字段时，detail 保持通用文案、不带 field")
    void typeMismatchHasNoFieldProperty() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error", new IllegalArgumentException("Cannot deserialize value of type int from String \"abc\""),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handlerFor().handleUnreadableBody(e, request));

        assertThat(problem.getDetail()).contains("字段类型与接口定义不一致").doesNotContain("未知字段");
        // 没有任何自定义属性时 ProblemDetail#getProperties 可能为 null，先归一成空 map 再断言
        assertThat(problem.getProperties() == null ? Map.of() : problem.getProperties())
                .doesNotContainKey("field");
    }

    @Test
    @DisplayName("类名叫 UnrecognizedPropertyException、但取不到字段名时退回通用文案（不为这点小事 500）")
    void unrecognizedWithoutGetterFallsBack() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "boom", new UnrecognizedPropertyException("no getPropertyName here"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handlerFor().handleUnreadableBody(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getProperties() == null ? Map.of() : problem.getProperties())
                .doesNotContainKey("field");
    }

    @Test
    @DisplayName("cause 自己指向自己时沿链遍历不死循环")
    void selfCausedBodyErrorDoesNotHang() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "boom", new SelfCausedException("自引用"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = body(handlerFor().handleUnreadableBody(e, request));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isNotBlank();
    }

    private static ApiExceptionHandler handlerFor() {
        return new ApiExceptionHandler();
    }

    /** 类名刻意与 Jackson 的异常同名：模拟"取不到 getPropertyName"的退化路径。 */
    private static final class UnrecognizedPropertyException extends RuntimeException {

        private UnrecognizedPropertyException(String message) {
            super(message);
        }
    }

    /** cause 指向自己：遍历不判 {@code cursor != cursor.getCause()} 就会死循环。 */
    private static final class SelfCausedException extends RuntimeException {

        private SelfCausedException(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable getCause() {
            return this;
        }
    }

    @Test
    @DisplayName("走到 MVC 层：空 body 是 400 而不是 500，且提示缺请求体")
    void missingBodyOverMvcIsBadRequest() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new OrderEventController(mock(OrderEventPublisher.class), mock(EventTracker.class)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new JacksonJsonHttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/order-events").contentType("application/json").content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("缺少请求体：该接口需要 JSON 请求体"));
    }
}