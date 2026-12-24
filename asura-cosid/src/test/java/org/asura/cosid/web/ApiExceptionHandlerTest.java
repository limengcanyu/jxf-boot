package org.asura.cosid.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

import java.util.NoSuchElementException;

/**
 * 错误出口的单元测试。
 *
 * <p>这个 handler 的价值全在"前端只需要一套映射"上，所以每条用例断言的是
 * <b>status + title + detail 三件套</b>，而不是"有没有返回"。特别是框架 4xx 的兜底：
 * 父类默认给英文原因短语（{@code Not Found}），和业务 400 的中文 title 混在一起时，
 * 前端就得维护两套映射——这是这个类存在的唯一理由。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static WebRequest request() {
        return new ServletWebRequest(new MockHttpServletRequest());
    }

    @Test
    @DisplayName("IllegalArgumentException → 400，消息原样作为 detail")
    void illegalArgumentBecomesBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("count 必须在 1 到 1000 之间"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("count 必须在 1 到 1000 之间");
    }

    /** 空消息不能变成 `detail: null`：前端拿到 null 会显示"undefined"或者干脆不显示错误。 */
    @Test
    @DisplayName("IllegalArgumentException 没有消息时给出兜底文案")
    void illegalArgumentWithoutMessageFallsBack() {
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException()).getDetail())
                .isEqualTo("请求参数不合法");
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException("   ")).getDetail())
                .isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("NoSuchElementException → 404，并保留原始消息")
    void noSuchElementBecomesNotFound() {
        ProblemDetail problem = handler.handleNotFound(
                new NoSuchElementException("当前部署没有启用租约机器号（cosid.machine.leased 未开启或租约已失效）"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).contains("没有启用租约机器号");
    }

    /** 未预期异常不能把堆栈或 SQL 片段回给调用方，detail 必须是固定文案。 */
    @Test
    @DisplayName("其它异常 → 500，detail 固定为“服务内部错误”，不泄漏异常消息")
    void unexpectedBecomesInternalError() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("jdbc:mysql://10.0.0.9 password=root"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("服务端错误");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误").doesNotContain("10.0.0.9");
    }

    /**
     * 框架 4xx 的兜底：{@code handleExceptionInternal} 是 protected，测试放在同包直接调。
     * 六个分支（400/404/405/406/415/5xx）逐个钉住，剩下的 default 分支用 403 验。
     */
    @Test
    @DisplayName("框架 400：中文 title，detail 回显状态码")
    void internalBadRequest() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("bad"), null, new HttpHeaders(), HttpStatusCode.valueOf(400), request()));

        assertThat(body.getStatus()).isEqualTo(400);
        assertThat(body.getTitle()).isEqualTo("请求参数不合法");
        assertThat(body.getDetail()).isEqualTo("请求未能完成：HTTP 400");
    }

    @Test
    @DisplayName("框架 404：不再回父类的英文 Not Found")
    void internalNotFound() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("nf"), null, new HttpHeaders(), HttpStatusCode.valueOf(404), request()));

        assertThat(body.getTitle()).isEqualTo("资源不存在");
        assertThat(body.getDetail()).isEqualTo("资源不存在：该路径没有对应的接口");
    }

    @Test
    @DisplayName("框架 405：提示本模块只接受 GET")
    void internalMethodNotAllowed() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("mna"), null, new HttpHeaders(), HttpStatusCode.valueOf(405), request()));

        assertThat(body.getTitle()).isEqualTo("请求方法不支持");
        assertThat(body.getDetail()).contains("只接受 GET");
    }

    @Test
    @DisplayName("框架 406：提示只提供 application/json")
    void internalNotAcceptable() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("na"), null, new HttpHeaders(), HttpStatusCode.valueOf(406), request()));

        assertThat(body.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(body.getDetail()).contains("application/json");
    }

    @Test
    @DisplayName("框架 415：提示不接受请求体")
    void internalUnsupportedMediaType() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("umt"), null, new HttpHeaders(), HttpStatusCode.valueOf(415), request()));

        assertThat(body.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(body.getDetail()).contains("不接受请求体");
    }

    @Test
    @DisplayName("框架 5xx：title 走服务端错误分支")
    void internalServerError() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("ise"), null, new HttpHeaders(), HttpStatusCode.valueOf(503), request()));

        assertThat(body.getTitle()).isEqualTo("服务端错误");
        assertThat(body.getDetail()).isEqualTo("请求未能完成：HTTP 503");
    }

    /** 既不是 4xx 那几种、也不是 5xx 的（比如 403）：落到"请求无法完成"，detail 带状态码便于排查。 */
    @Test
    @DisplayName("框架 403：走 default 分支")
    void internalForbiddenFallsBack() {
        ProblemDetail body = bodyOf(handler.handleExceptionInternal(
                new RuntimeException("fb"), null, new HttpHeaders(), HttpStatusCode.valueOf(403), request()));

        assertThat(body.getStatus()).isEqualTo(403);
        assertThat(body.getTitle()).isEqualTo("请求无法完成");
        assertThat(body.getDetail()).isEqualTo("请求未能完成：HTTP 403");
    }

    /** 响应头必须原样带出来：框架 405 会在 Allow 头里写支持的方法，丢了前端没法自动纠正。 */
    @Test
    @DisplayName("框架响应的 headers 原样保留")
    void internalKeepsHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.ALLOW, "GET");

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new RuntimeException("mna"), null, headers, HttpStatusCode.valueOf(405), request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.ALLOW)).isEqualTo("GET");
    }

    private static ProblemDetail bodyOf(ResponseEntity<Object> response) {
        assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
        return (ProblemDetail) response.getBody();
    }
}