package org.asura.elasticsearch.web.exception;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import java.util.List;

/**
 * 统一异常出口：五类错误必须都是同一个 {@code ProblemDetail} 形状，且各自状态码正确。
 *
 * <p>整改前的坑是"同一个 400 有两种 JSON"：service 抛的 {@code IllegalArgumentException} 是
 * {@code {detail,status,title}}，而 {@code @Valid} 失败、JSON 解析失败走 Spring 默认处理器，
 * 返回 {@code {timestamp,status,error,path}}——前端没法定同一个错误字段。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    /** 只为让 instance 有值；断言里会核对它。 */
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/products");

    @Test
    @DisplayName("商品不存在：404，detail 保留是哪个 id")
    void notFound() {
        ProblemDetail problem = handler.handleNotFound(new ProductNotFoundException("p-1"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
        assertThat(problem.getDetail()).isEqualTo("索引中没有商品: id=p-1");
    }

    @Test
    @DisplayName("搜索条件自相矛盾：400，detail 用业务原话")
    void badRequest() {
        ProblemDetail problem = handler.handleBadRequest(new IllegalArgumentException("minPrice 不能大于 maxPrice"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("搜索条件非法");
        assertThat(problem.getDetail()).isEqualTo("minPrice 不能大于 maxPrice");
    }

    @Test
    @DisplayName("校验失败：400，detail 点名每个字段，errors 可编程读取")
    void validation() {
        ProblemDetail problem = handler.handleValidation(validationException(
                new FieldError("req", "price", -1.0, false, null, null, "价格不能为负"),
                new FieldError("req", "name", "  ", false, null, null, "不能为空")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        // 按字段名排序，保证文案稳定
        assertThat(problem.getDetail()).isEqualTo("name: 不能为空；price: 价格不能为负");
        assertThat(problem.getProperties()).containsEntry("errors",
                java.util.Map.of("name", "不能为空", "price", "价格不能为负"));
    }

    @Test
    @DisplayName("校验失败但错误项没有 message 时给兜底文案，不是 null")
    void validationWithoutMessage() {
        ProblemDetail problem = handler.handleValidation(validationException(
                new FieldError("req", "stock", 0, false, null, null, null)), request).getBody();

        assertThat(problem.getDetail()).isEqualTo("stock: 不合法");
    }

    @Test
    @DisplayName("校验失败但一条字段错误都没有时给兜底文案，不给空 detail")
    void validationWithoutFieldErrors() {
        ProblemDetail problem = handler.handleValidation(validationException(), request).getBody();

        assertThat(problem.getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("枚举值拼错：400，detail 直接告诉调用方可选值（原样透出 creator 的提示）")
    void unreadableWithBusinessReason() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new IllegalArgumentException("sort 只能是 RELEVANCE / PRICE_ASC / PRICE_DESC / NEWEST，当前收到: cheap")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求体无法解析");
        assertThat(problem.getDetail()).contains("PRICE_ASC").contains("cheap");
    }

    @Test
    @DisplayName("JSON 语法错：400，只给一句可读提示，不把 Jackson 的引用链丢给前端")
    void unreadableWithoutBusinessReason() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new IllegalStateException("boom")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("Jackson 的结构错：只留第一句，砍掉「at [Source: ...]」这类噪音")
    void unreadableFromJacksonKeepsFirstSentence() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException(
                        "Cannot deserialize value of type `double` from String \"abc\" at [Source: (String)\"{}\"; line: 1, column: 12]")), request).getBody();

        assertThat(problem.getDetail())
                .isEqualTo("Cannot deserialize value of type `double` from String \"abc\"")
                .doesNotContain("at [Source");
    }

    @Test
    @DisplayName("Jackson 3 的解析异常（类名 DatabindException）也按原话返回")
    void unreadableFromJackson3UsesOriginalMessage() {
        // HTTP 层跑的是 Jackson 3，真实抛的是 MismatchedInputException，父类链上有 DatabindException。
        // 按简单名比对的两个分支必须都能命中——只测 Jackson 2 的 JsonMappingException 时，
        // 「DatabindException」那一半取反了也没人发现。
        Throwable jackson3 = org.assertj.core.api.Assertions.catchThrowable(() -> JsonMapper.builder().build()
                .readValue("{\"price\":\"abc\"}", PriceOnly.class));

        assertThat(jackson3).isNotNull();
        ProblemDetail problem = handler.handleUnreadable(unreadable(jackson3), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("abc").doesNotContain("at [Source");
    }

    @Test
    @DisplayName("originalMessage 本身就以 at [Source 开头：没有可留的第一句，原样返回")
    void unreadableWhereMessageStartsAtSourceMarker() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException(" at [Source: (String)\"{}\"")), request).getBody();

        // cut == 0 时不能 substring(0, 0) 把整条消息砍成空串
        assertThat(problem.getDetail()).isEqualTo(" at [Source: (String)\"{}\"");
    }

    @Test
    @DisplayName("没有 location 的 Jackson 错误：原样返回，不硬砍")
    void unreadableFromJacksonWithoutLocation() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException("Unexpected character '{'")), request).getBody();

        assertThat(problem.getDetail()).isEqualTo("Unexpected character '{'");
    }

    @Test
    @DisplayName("例外链上的 IllegalArgumentException 没 message 时继续往下找，最后给兜底提示")
    void unreadableWithMessageLessCause() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new IllegalArgumentException()), request).getBody();

        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("未知字段：400 说人话并把字段名平铺到 field，不再拿全类名当「类型不一致」讲")
    void unreadableUnknownFieldIsNamed() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new UnrecognizedPropertyException("id", "Unrecognized field \"id\" "
                        + "(class org.asura.elasticsearch.web.dto.IndexProductRequest), not marked as ignorable")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求体包含未知字段：id，请检查字段拼写");
        assertThat(problem.getProperties()).containsEntry("field", "id");
    }

    @Test
    @DisplayName("同名异常取不到字段名（或名字为空白）：退回通用文案，不额外抛错")
    void unknownFieldWithoutNameFallsBack() {
        ProblemDetail noGetter = handler.handleUnreadable(unreadable(new WithoutGetter.UnrecognizedPropertyException()), request).getBody();
        ProblemDetail blankName = handler.handleUnreadable(
                unreadable(new UnrecognizedPropertyException("   ", "Unrecognized field")), request).getBody();

        assertThat(noGetter.getDetail()).contains("字段类型不匹配");
        assertThat(noGetter.getProperties() == null ? java.util.Map.of() : noGetter.getProperties()).doesNotContainKey("field");
        assertThat(blankName.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("getPropertyName 返回的不是字符串：当作取不到名字，退回通用文案")
    void unknownFieldWithOddNameTypeFallsBack() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new OddName.UnrecognizedPropertyException()), request).getBody();

        assertThat(problem.getDetail()).contains("字段类型不匹配").doesNotContain("未知字段");
    }

    @Test
    @DisplayName("cause 自引用（getCause 返回 this）：不死循环，照常出 400")
    void selfCausedExceptionDoesNotHang() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new SelfCausedException("boom")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    @DisplayName("Jackson 连 originalMessage 都是 null 时也给兜底提示，不给 null detail")
    void unreadableFromJacksonWithoutOriginalMessage() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException((String) null)), request).getBody();

        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("ES 执行失败：503，不透出集群信息")
    void searchFailure() {
        ProblemDetail problem = handler.handleSearchFailure(
                new ProductSearchException("商品检索失败", new java.io.IOException("cluster-7 refused")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getDetail()).doesNotContain("cluster-7");
    }

    @Test
    @DisplayName("兜底：带着 ErrorResponse 的异常保留自己的状态码，别改成 500")
    void unexpectedKeepsOwnStatus() {
        ProblemDetail problem = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no such route"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("兜底：普通运行时异常 500，detail 固定且不漏异常原文")
    void unexpected() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("index_not_found_exception"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).isEqualTo("请稍后重试").doesNotContain("index_not_found");
    }

    @Test
    @DisplayName("信封三件套：响应头写死 problem+json、type 非 null、instance 指回路径")
    void envelopeShape() {
        ResponseEntity<ProblemDetail> response = handler.handleNotFound(new ProductNotFoundException("p-1"), request);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getType()).hasToString("about:blank");
        assertThat(response.getBody().getInstance()).hasToString("/api/products");
    }

    @Test
    @DisplayName("未知路径 → 404，detail 是中文「接口不存在」而不是 No static resource")
    void mapsNoResourceFound() {
        ProblemDetail problem = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/nope", "/nope"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).contains("POST").contains("/api/products").doesNotContain("No static resource");
    }

    @Test
    @DisplayName("关掉静态资源映射后的 NoHandlerFound 走同一条：404")
    void mapsNoHandlerFound() {
        ProblemDetail problem = handler.handleNoHandler(
                new NoHandlerFoundException("GET", "/nope", new HttpHeaders()), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getDetail()).contains("/nope");
    }

    @Test
    @DisplayName("方法写错 → 405，并把支持的方法列出来")
    void mapsMethodNotSupported() {
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("GET/POST").contains("PUT");
        assertThat(problem.getProperties().get("supported").toString()).contains("GET").contains("POST");
    }

    @Test
    @DisplayName("不知道支持什么方法时只说「不支持 X」，不能拼出空列表")
    void mapsMethodNotSupportedWithoutList() {
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH", (List<String>) null), request).getBody();

        assertThat(problem.getDetail()).isEqualTo("该接口不支持 PATCH 方法");
        assertThat(problem.getProperties().get("supported").toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("Content-Type 不对 → 415，说清只收什么")
    void mapsMediaTypeNotSupported() {
        ProblemDetail problem = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(problem.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(problem.getDetail()).contains("application/json").contains("text/plain");
        // 机器可读的那一份也要在：前端按 supported 决定改用什么 Content-Type
        assertThat(problem.getProperties().get("supported").toString()).contains("[application/json]");
    }

    @Test
    @DisplayName("Content-Type 缺失时 detail 不出现 null")
    void mapsMediaTypeNotSupportedWithoutReceivedType() {
        ProblemDetail problem = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException((MediaType) null, List.of(MediaType.APPLICATION_JSON)),
                request).getBody();

        assertThat(problem.getDetail()).contains("未知类型").doesNotContain("null");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406，要把能产出什么告诉客户端")
    void mapsNotAcceptable() {
        ProblemDetail problem = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE.value());
        assertThat(problem.getTitle()).isEqualTo("无法产出客户端要求的格式");
        assertThat(problem.getProperties().get("producible").toString()).contains("application/json");
    }

    @Test
    @DisplayName("兜底里的框架默认英文标题要换成中文，状态码保持不动")
    void unexpectedTranslatesDefaultTitle() {
        ProblemDetail problem = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.CONFLICT, "already exists"), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("资源已存在");
    }

    @Test
    @DisplayName("自带中文标题时不被覆盖；非标准状态码（HttpStatus.resolve 为 null）原样保留")
    void unexpectedKeepsCustomTitleAndOddStatus() {
        ProblemDetail custom = ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(400), "自定义");
        custom.setTitle("业务自定义");
        ProblemDetail kept = handler.handleUnexpected(new FakeErrorResponse(custom), request).getBody();

        ProblemDetail odd = ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(999), "自定义");
        ProblemDetail oddBody = handler.handleUnexpected(new FakeErrorResponse(odd), request).getBody();

        assertThat(kept.getTitle()).isEqualTo("业务自定义");
        assertThat(oddBody.getStatus()).isEqualTo(999);
    }

    @Test
    @DisplayName("没有请求上下文（request 为 null）时也能造信封，只是不写 instance")
    void unexpectedWithoutRequestStillAnswers() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("boom"), null).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getInstance()).isNull();
    }

    @Test
    @DisplayName("兜底的标题表覆盖 400/500/503，别只翻 404 和 409")
    void unexpectedTranslatesEveryCommonStatus() {
        assertThat(handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad"), request).getBody().getTitle())
                .isEqualTo("请求有误");
        assertThat(handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "boom"), request).getBody().getTitle())
                .isEqualTo("服务器内部错误");
        assertThat(handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "later"), request).getBody().getTitle())
                .isEqualTo("服务不可用");
    }

    @Test
    @DisplayName("冷门状态码不硬翻，退回标准 reason phrase")
    void titleFallsBackToReasonPhrase() {
        ProblemDetail problem = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, "teapot"), request).getBody();

        assertThat(problem.getTitle()).isEqualTo("I'm a teapot");
    }

    private static MethodArgumentNotValidException validationException(FieldError... errors) {
        try {
            MethodParameter parameter =
                    new MethodParameter(Handler.class.getDeclaredMethod("handle", Object.class), 0);
            BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
            for (FieldError error : errors) {
                binding.addError(error);
            }
            return new MethodArgumentNotValidException(parameter, binding);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpMessageNotReadableException unreadable(Throwable cause) {
        HttpInputMessage message = new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return InputStream.nullInputStream();
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        };
        return new HttpMessageNotReadableException("JSON parse error", cause, message);
    }

    /** 只为拿到一个 MethodParameter 的占位方法。 */
    static class Handler {
        @SuppressWarnings("unused")
        void handle(Object body) {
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


    @Test
    @DisplayName("原话取不到（getOriginalMessage 自己抛）时退回通用提示，不给空 detail")
    void unreadableWhenOriginalMessageThrows() {
        ProblemDetail problem = handler.handleUnreadable(
                unreadable(new ThrowingGetter.JsonMappingException()), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("字段类型不匹配").isNotBlank();
    }

    @Test
    @DisplayName("原话是空白串时也算取不到：不能把空 detail 回给调用方")
    void unreadableWhenOriginalMessageIsBlank() {
        ProblemDetail problem = handler.handleUnreadable(
                unreadable(new BlankGetter.JsonMappingException()), request).getBody();

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("字段类型不匹配").isNotBlank();
    }

    /** 给 Jackson 3 造一个"字符串填数字列"的解析错误用。 */
    private record PriceOnly(Double price) {
    }

    /**
     * 简单名恰好是 {@code JsonMappingException}，但 {@code getOriginalMessage()} 只返回空白——
     * Jackson 在某些层级只给空串，这时按"取不到"处理，退回通用文案。
     */
    private static final class BlankGetter {

        private static final class JsonMappingException extends RuntimeException {

            private JsonMappingException() {
                super("原始消息是空白");
            }

            public String getOriginalMessage() {
                return "   ";
            }
        }
    }

    /**
     * 简单名恰好是 {@code JsonMappingException}（处理器按 {@code getSimpleName()} 比对，
     * 外层类前缀会让匹配失败），但 {@code getOriginalMessage()} 自己抛。
     */
    private static final class ThrowingGetter {

        private static final class JsonMappingException extends RuntimeException {

            private JsonMappingException() {
                super("原始消息取不到");
            }

            public String getOriginalMessage() {
                throw new IllegalStateException("boom");
            }
        }
    }

    /** cause 链自引用：验证 readableReason 的循环有出口。 */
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
    /** 只为了带上一个自定义的 {@link ProblemDetail}：异常本身是 RuntimeException + ErrorResponse。 */
    private static final class FakeErrorResponse extends RuntimeException
            implements org.springframework.web.ErrorResponse {

        private final ProblemDetail body;

        private FakeErrorResponse(ProblemDetail body) {
            super(body.getDetail());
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
}
