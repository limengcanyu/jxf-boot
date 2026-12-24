package org.asura.redis.jedis.web;

import org.asura.redis.jedis.exception.CacheMissException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 异常出口的分支测试。
 *
 * <p>重点是两块：一是"小数给了整数字段"要翻译成点名 + 收到什么，不能把 Jackson 原文
 * {@code Cannot coerce Floating-point value (1.9) to `int` value} 直接透给调用方；
 * 二是兜底分支只回通用文案，真实异常只进日志。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static final MockHttpInputMessage EMPTY = new MockHttpInputMessage(new byte[0]);

    @Test
    @DisplayName("小数给整数字段：400 + 字段名 + 收到的值")
    void fractionalValueIsNamed() {
        ProblemDetail detail = handler.onUnreadable(unreadable(
                "JSON parse error: Cannot coerce Floating-point value (1.9) to `int` value"
                        + " (through reference chain: org.asura.redis.jedis.dto.CacheEntry[\"ttlSeconds\"])"));

        assertEquals(HttpStatus.BAD_REQUEST.value(), detail.getStatus());
        assertEquals("参数类型不对", detail.getTitle());
        assertEquals("字段 ttlSeconds 只能是整数，收到小数 1.9", detail.getDetail());
        assertEquals("ttlSeconds", detail.getProperties().get("field"));
        assertEquals("1.9", detail.getProperties().get("rejectedValue"));
    }

    @Test
    @DisplayName("小数给整数字段但拿不到引用链：字段名说“该字段”，不编一个")
    void fractionalValueWithoutReferenceChain() {
        ProblemDetail detail = handler.onUnreadable(unreadable(
                "Cannot coerce Floating-point value (-0.5) to `int` value"));

        assertEquals("字段 该字段 只能是整数，收到小数 -0.5", detail.getDetail());
        assertEquals("该字段", detail.getProperties().get("field"));
    }

    @Test
    @DisplayName("引用链有多段时取最后一段")
    void lastFieldWins() {
        ProblemDetail detail = handler.onUnreadable(unreadable(
                "Cannot coerce Floating-point value (2.5) to `int` value"
                        + " (through reference chain: org.asura.redis.jedis.dto.Order[\"items\"]"
                        + "[\"quantity\"])"));

        assertEquals("quantity", detail.getProperties().get("field"));
    }

    @Test
    @DisplayName("JSON 语法错：回通用文案，不提 Jackson")
    void malformedJson() {
        ProblemDetail detail = handler.onUnreadable(unreadable(
                "Unexpected character ('}' (code 125)): expected a value"));

        assertEquals("请求体不是合法的 JSON", detail.getDetail());
        assertEquals("请求体不合法", detail.getTitle());
        assertNull(detail.getProperties());
    }

    @Test
    @DisplayName("异常没有 message 时不 NPE")
    void missingMessage() {
        ProblemDetail detail = handler.onUnreadable(
                new HttpMessageNotReadableException(null, null, EMPTY));

        assertEquals("请求体不是合法的 JSON", detail.getDetail());
    }

    @Test
    @DisplayName("cause 链自引用时不死循环")
    void selfReferencingCauseChain() {
        // 只要求"能返回"，不要求具体文案：自引用 cause 链在防御缺失时会死循环，
        // 测试直接挂住而不是断言失败，所以这里跑通本身就是结论
        ProblemDetail detail = handler.onUnreadable(new SelfCaused());
        assertEquals("请求体不是合法的 JSON", detail.getDetail());
    }

    @Test
    @DisplayName("参数不合法：400 用异常自带的文案")
    void illegalArgument() {
        ProblemDetail detail = handler.onIllegalArgument(
                new IllegalArgumentException("ttlSeconds 必须是正整数，收到 0"));

        assertEquals(HttpStatus.BAD_REQUEST.value(), detail.getStatus());
        assertEquals("参数不合法", detail.getTitle());
        assertEquals("ttlSeconds 必须是正整数，收到 0", detail.getDetail());
    }

    @Test
    @DisplayName("查询参数类型不对：400 指出是哪个参数")
    void typeMismatch() throws Exception {
        ProblemDetail detail = handler.onTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "limit", limitParameter(),
                        new NumberFormatException("For input string: \"abc\"")));

        assertEquals(HttpStatus.BAD_REQUEST.value(), detail.getStatus());
        assertEquals("参数类型不对", detail.getTitle());
        assertEquals("参数 limit 的值无法解析：abc", detail.getDetail());
        assertEquals("limit", detail.getProperties().get("parameter"));
    }

    @Test
    @DisplayName("少传必填参数：400 指出参数名")
    void missingParameter() {
        ProblemDetail detail = handler.onMissingParameter(
                new MissingServletRequestParameterException("name", "String"));

        assertEquals("缺少参数", detail.getTitle());
        assertEquals("缺少必填参数：name", detail.getDetail());
    }

    @Test
    @DisplayName("路径不存在：404，resourcePath 带不带前导斜杠都不会拼出 //")
    void noResource() {
        ProblemDetail withSlash = handler.onNoResource(
                new NoResourceFoundException(HttpMethod.GET, "static", "/nope"));
        ProblemDetail withoutSlash = handler.onNoResource(
                new NoResourceFoundException(HttpMethod.GET, "static", "nope"));

        assertEquals(HttpStatus.NOT_FOUND.value(), withSlash.getStatus());
        assertEquals("接口不存在", withSlash.getTitle());
        assertEquals("接口不存在：/nope", withSlash.getDetail());
        assertEquals("接口不存在：/nope", withoutSlash.getDetail());

        // resourcePath 为 null 时不能 NPE、也不能拼出 "接口不存在：/null"
        NoResourceFoundException nullPath = mock(NoResourceFoundException.class);
        when(nullPath.getResourcePath()).thenReturn(null);
        assertEquals("接口不存在：/", handler.onNoResource(nullPath).getDetail());
    }

    @Test
    @DisplayName("方法不支持：405")
    void methodNotSupported() {
        ProblemDetail detail = handler.onMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST"));

        assertEquals(HttpStatus.METHOD_NOT_ALLOWED.value(), detail.getStatus());
        assertEquals("请求方法不支持", detail.getTitle());
        assertEquals("不支持 POST 方法", detail.getDetail());
    }

    @Test
    @DisplayName("Content-Type 不支持：415，不落到兜底变 500")
    void mediaTypeNotSupported() {
        ProblemDetail detail = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("text/plain"));

        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(), detail.getStatus());
        assertEquals("Content-Type 不支持", detail.getTitle());
        assertEquals("请用 application/json 提交请求体", detail.getDetail());
    }

    @Test
    @DisplayName("未预期异常：500 只回通用文案，不透实现细节")
    void unexpected() {
        ProblemDetail detail = handler.onUnexpected(
                new IllegalStateException("Redis 连接断了 host=127.0.0.1 password=xxx"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), detail.getStatus());
        assertEquals("服务器处理请求时出错，请稍后重试", detail.getDetail());
        assertEquals("服务器内部错误", detail.getTitle());
        assertTrue(!detail.getDetail().contains("password"));
    }

    /** 造一个带 cause 的 HttpMessageNotReadableException */
    private static HttpMessageNotReadableException unreadable(String leafMessage) {
        return new HttpMessageNotReadableException("JSON parse error",
                new InnerFailure(leafMessage), EMPTY);
    }

    private static MethodParameter limitParameter() throws Exception {
        Method method = Sample.class.getDeclaredMethod("limit", int.class);
        return new MethodParameter(method, 0);
    }

    /** 内层异常的 message 就是被测内容 */
    private static final class InnerFailure extends RuntimeException {
        InnerFailure(String message) {
            super(message);
        }
    }

    /** cause 指向自己的异常：readableReason 之类的实现不防会死循环 */
    private static final class SelfCaused extends HttpMessageNotReadableException {
        SelfCaused() {
            super("boom", null, EMPTY);
        }

        @Override
        public synchronized Throwable getCause() {
            return this;
        }

        @Override
        public String getMessage() {
            return "自引用";
        }
    }

    /** 只是给 {@link MethodParameter} 找一个带 int 参数的方法 */
    private static final class Sample {
        void limit(int limit) {
            // 仅用于反射取 MethodParameter
        }
    }
    @Test
    @DisplayName("缓存未命中：404 带信封与 key，不再是零字节 body")
    void cacheMiss() {
        ProblemDetail detail = handler.onCacheMiss(new CacheMissException("user:1"));

        assertEquals(HttpStatus.NOT_FOUND.value(), detail.getStatus());
        assertEquals("缓存未命中", detail.getTitle());
        assertEquals("缓存未命中：user:1", detail.getDetail());
        assertEquals("user:1", detail.getProperties().get("key"));
    }

}