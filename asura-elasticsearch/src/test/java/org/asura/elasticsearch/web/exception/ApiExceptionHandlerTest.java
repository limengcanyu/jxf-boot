package org.asura.elasticsearch.web.exception;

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
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;

/**
 * 统一异常出口：五类错误必须都是同一个 {@code ProblemDetail} 形状，且各自状态码正确。
 *
 * <p>整改前的坑是"同一个 400 有两种 JSON"：service 抛的 {@code IllegalArgumentException} 是
 * {@code {detail,status,title}}，而 {@code @Valid} 失败、JSON 解析失败走 Spring 默认处理器，
 * 返回 {@code {timestamp,status,error,path}}——前端没法定同一个错误字段。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("商品不存在：404，detail 保留是哪个 id")
    void notFound() {
        ProblemDetail problem = handler.handleNotFound(new ProductNotFoundException("p-1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("商品不存在");
        assertThat(problem.getDetail()).isEqualTo("索引中没有商品: id=p-1");
    }

    @Test
    @DisplayName("搜索条件自相矛盾：400，detail 用业务原话")
    void badRequest() {
        ProblemDetail problem = handler.handleBadRequest(new IllegalArgumentException("minPrice 不能大于 maxPrice"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("搜索条件非法");
        assertThat(problem.getDetail()).isEqualTo("minPrice 不能大于 maxPrice");
    }

    @Test
    @DisplayName("校验失败：400，detail 点名每个字段，errors 可编程读取")
    void validation() {
        ProblemDetail problem = handler.handleValidation(validationException(
                new FieldError("req", "price", -1.0, false, null, null, "价格不能为负"),
                new FieldError("req", "name", "  ", false, null, null, "不能为空")));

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
                new FieldError("req", "stock", 0, false, null, null, null)));

        assertThat(problem.getDetail()).isEqualTo("stock: 不合法");
    }

    @Test
    @DisplayName("校验失败但一条字段错误都没有时给兜底文案，不给空 detail")
    void validationWithoutFieldErrors() {
        ProblemDetail problem = handler.handleValidation(validationException());

        assertThat(problem.getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("枚举值拼错：400，detail 直接告诉调用方可选值（原样透出 creator 的提示）")
    void unreadableWithBusinessReason() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new IllegalArgumentException("sort 只能是 RELEVANCE / PRICE_ASC / PRICE_DESC / NEWEST，当前收到: cheap")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求体无法解析");
        assertThat(problem.getDetail()).contains("PRICE_ASC").contains("cheap");
    }

    @Test
    @DisplayName("JSON 语法错：400，只给一句可读提示，不把 Jackson 的引用链丢给前端")
    void unreadableWithoutBusinessReason() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new IllegalStateException("boom")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("Jackson 的结构错：只留第一句，砍掉「at [Source: ...]」这类噪音")
    void unreadableFromJacksonKeepsFirstSentence() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException(
                        "Cannot deserialize value of type `double` from String \"abc\" at [Source: (String)\"{}\"; line: 1, column: 12]")));

        assertThat(problem.getDetail())
                .isEqualTo("Cannot deserialize value of type `double` from String \"abc\"")
                .doesNotContain("at [Source");
    }

    @Test
    @DisplayName("没有 location 的 Jackson 错误：原样返回，不硬砍")
    void unreadableFromJacksonWithoutLocation() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException("Unexpected character '{'")));

        assertThat(problem.getDetail()).isEqualTo("Unexpected character '{'");
    }

    @Test
    @DisplayName("例外链上的 IllegalArgumentException 没 message 时继续往下找，最后给兜底提示")
    void unreadableWithMessageLessCause() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(new IllegalArgumentException()));

        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("Jackson 连 originalMessage 都是 null 时也给兜底提示，不给 null detail")
    void unreadableFromJacksonWithoutOriginalMessage() {
        ProblemDetail problem = handler.handleUnreadable(unreadable(
                new com.fasterxml.jackson.databind.JsonMappingException((String) null)));

        assertThat(problem.getDetail()).contains("字段类型不匹配");
    }

    @Test
    @DisplayName("ES 执行失败：503，不透出集群信息")
    void searchFailure() {
        ProblemDetail problem = handler.handleSearchFailure(
                new ProductSearchException("商品检索失败", new java.io.IOException("cluster-7 refused")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getDetail()).doesNotContain("cluster-7");
    }

    @Test
    @DisplayName("兜底：带着 ErrorResponse 的异常保留自己的状态码，别改成 500")
    void unexpectedKeepsOwnStatus() {
        ProblemDetail problem = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no such route"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
    }

    @Test
    @DisplayName("兜底：普通运行时异常 500，detail 固定且不漏异常原文")
    void unexpected() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("index_not_found_exception"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).isEqualTo("请稍后重试").doesNotContain("index_not_found");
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
}