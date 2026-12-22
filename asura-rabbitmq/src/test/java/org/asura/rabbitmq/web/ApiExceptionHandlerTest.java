package org.asura.rabbitmq.web;

import java.util.List;

import org.asura.rabbitmq.exception.BlankNoticeException;
import org.asura.rabbitmq.exception.MessageNotRoutableException;
import org.asura.rabbitmq.exception.MessagePublishException;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常翻译表的单元测试：状态码是前端分流重试策略的唯一依据，选错就白重试。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("订单不存在 → 404")
    void orderNotFoundIsNotFound() {
        ProblemDetail problem = handler.handleNotFound(new OrderNotFoundException("o-1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("订单不存在: o-1");
    }

    @Test
    @DisplayName("消息发不出去（拒绝/退回）→ 503，让调用方重试")
    void publishFailuresAreServiceUnavailable() {
        ProblemDetail rejected = handler.handlePublishFailure(
                new MessagePublishException("broker 拒绝接收消息: nack"));
        ProblemDetail notRoutable = handler.handlePublishFailure(
                new MessageNotRoutableException("ex", "rk"));

        assertThat(rejected.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(rejected.getTitle()).isEqualTo("消息发送失败");
        assertThat(notRoutable.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(notRoutable.getDetail()).contains("ex").contains("rk");
    }

    @Test
    @DisplayName("字段校验失败 → 400，多个字段用分号连接")
    void validationFailureListsFields() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Payload(), "request");
        binding.rejectValue("itemName", "NotBlank", "商品名不能为空");
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                new MethodParameter(Endpoint.class.getDeclaredMethod("create", Payload.class), 0), binding);

        ProblemDetail problem = handler.handleValidation(ex);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("itemName: 商品名不能为空");
    }

    @Test
    @DisplayName("坏 JSON / 缺参数 / 类型不匹配 → 一律 400，不再是 500")
    void clientErrorsAreBadRequest() {
        ProblemDetail unreadable = handler.handleBadRequest(new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0])));
        ProblemDetail missingParam = handler.handleBadRequest(
                new MissingServletRequestParameterException("message", "String"));
        ProblemDetail typeMismatch = handler.handleBadRequest(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "id", null, null));

        assertThat(unreadable.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(missingParam.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(typeMismatch.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(unreadable.getTitle()).isEqualTo("请求参数不合法");
        assertThat(unreadable.getDetail()).contains("JSON");
    }

    @Test
    @DisplayName("方法不支持 → 405，detail 是中文并列出支持的方法")
    void methodNotSupportedIsNotAllowed() {
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("PUT").contains("GET").doesNotContain("is not supported");
    }

    @Test
    @DisplayName("方法不支持但引擎给不出支持列表时，detail 写“未知”而不是 null")
    void methodNotSupportedWithoutSupportedList() {
        // 单参构造器的 getSupportedHttpMethods() 本来就是 null，别拿它当"有支持列表"的样本
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("TRACE"));

        assertThat(problem.getDetail()).contains("TRACE").contains("未知");
    }

    @Test
    @DisplayName("路径不存在 → 404，不是 500（GET /orders 漏了 /api 前缀就是这个 500）")
    void noResourceIsNotFound() {
        ProblemDetail problem = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "No static resource orders.", "orders"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("路径不存在");
        assertThat(problem.getDetail()).isEqualTo("路径不存在: /orders");
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415，不是 500")
    void mediaTypeNotSupportedIs415() {
        ProblemDetail problem = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(problem.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(problem.getDetail()).contains("text/plain");
    }

    @Test
    @DisplayName("真正的未知异常 → 500，但对外只给通用文案，不泄漏堆栈")
    void unexpectedIsInternalErrorWithGenericDetail() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("db password=123456"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).doesNotContain("password");
    }

    @Test
    @DisplayName("detail 为 null 时回落为标题，避免响应里出现 \"detail\": null")
    void nullDetailFallsBackToTitle() {
        ProblemDetail problem = ReflectionTestUtils.invokeMethod(
                handler, "problem", HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", null);

        assertThat(problem).isNotNull();
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
    }

    /** 只用于拿到带注解的 MethodParameter。 */
    static class Endpoint {

        @SuppressWarnings("unused")
        public void create(Payload payload) {
        }
    }

    /** 可写 Bean，供 BeanPropertyBindingResult 解析字段。 */
    static class Payload {

        private String itemName;

        public String getItemName() {
            return itemName;
        }

        public void setItemName(String itemName) {
            this.itemName = itemName;
        }
    }
    @Test
    @DisplayName("空白广播 → 400，不是 202")
    void blankNoticeIsBadRequest() {
        ProblemDetail problem = handler.handleBlankNotice(new BlankNoticeException());

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("message: 广播内容不能为空");
    }

}