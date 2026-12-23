package org.asura.disruptor.exception;

import org.asura.disruptor.dto.ErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 错误出口的形状与文案。
 *
 * <p>改前这个模块只有 {@code {error,message}} 三条例外，其余框架异常落到 Spring 默认响应
 * {@code {timestamp,status,error,path}}：同一份 API 两套形状，{@code error} 还是英文
 * {@code Not Found} / {@code Unsupported Media Type}；406 更是 <b>空 body</b>。
 * 这里把六条出口逐条钉住，重点是"拿不到信息时的边界"也有确定文案。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("环满：429，原样透出中文消息")
    void bufferFullIs429() {
        ResponseEntity<ErrorResponse> res = handler.handleBufferFull(
                new BufferFullException("Disruptor 缓冲区已满，拒绝消息 type=order"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(res.getBody().error()).isEqualTo("buffer-full");
        assertThat(res.getBody().message()).contains("缓冲区已满");
    }

    @Test
    @DisplayName("环满的 429 带 Retry-After，调用方不用猜退避间隔")
    void bufferFullCarriesRetryAfter() {
        ResponseEntity<ErrorResponse> res = handler.handleBufferFull(
                new BufferFullException("Disruptor 缓冲区已满"));

        assertThat(res.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    }

    @Test
    @DisplayName("业务参数错：400，原样透出中文消息")
    void illegalArgumentIs400() {
        ResponseEntity<ErrorResponse> res = handler.handleBadArgument(new IllegalArgumentException("type 不能为空"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody().error()).isEqualTo("bad-request");
        assertThat(res.getBody().message()).isEqualTo("type 不能为空");
    }

    @Test
    @DisplayName("请求体不可读：400，固定文案（JSON 语法错与缺 body 同一条出口）")
    void unreadableBodyIs400() {
        // 这条异常没有"拿到原始 body"的稳定构造器，形状与 message 无关，mock 即可
        ResponseEntity<ErrorResponse> res = handler.handleUnreadableBody(
                mock(HttpMessageNotReadableException.class));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).isEqualTo(new ErrorResponse("bad-request", "请求体缺失或不是合法的 JSON"));
    }

    @Test
    @DisplayName("路径不存在：404，前导斜杠有无、空白、null 四种输入都归一成 /xxx")
    void notFoundNormalizesPath() {
        ResponseEntity<ErrorResponse> absolute = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ResponseEntity<ErrorResponse> relative = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));
        ResponseEntity<ErrorResponse> blank = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", ""));

        NoResourceFoundException nullPath = mock(NoResourceFoundException.class);
        when(nullPath.getResourcePath()).thenReturn(null);

        assertThat(absolute.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(absolute.getBody().error()).isEqualTo("not-found");
        // 不能无条件补斜杠：getResourcePath() 已带斜杠时再拼一个就成了 //api/nope
        assertThat(absolute.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(relative.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(blank.getBody().message()).isEqualTo("资源不存在：/");
        assertThat(handler.handleNotFound(nullPath).getBody().message()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("动词不对：405，点名收到的方法并列出支持哪些；列表缺失/为空都写未知")
    void methodNotSupportedListsSupportedMethods() {
        ResponseEntity<ErrorResponse> withList = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET")));

        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");
        when(noList.getSupportedHttpMethods()).thenReturn(null);

        HttpRequestMethodNotSupportedException emptyList = mock(HttpRequestMethodNotSupportedException.class);
        when(emptyList.getMethod()).thenReturn("DELETE");
        when(emptyList.getSupportedHttpMethods()).thenReturn(Set.of());

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(withList.getBody().error()).isEqualTo("method-not-allowed");
        assertThat(withList.getBody().message()).isEqualTo("请求方法不支持：DELETE，该路径支持：[GET]");
        assertThat(handler.handleMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
        assertThat(handler.handleMethodNotSupported(emptyList).getBody().message())
                .isEqualTo("请求方法不支持：DELETE，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不对：415，点名收到的类型并列出接受哪些")
    void mediaTypeNotSupportedListsAcceptedTypes() {
        ResponseEntity<ErrorResponse> withList = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));
        ResponseEntity<ErrorResponse> withoutList = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型"));

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(withList.getBody().error()).isEqualTo("unsupported-media-type");
        assertThat(withList.getBody().message()).contains("text/plain").contains("application/json");
        assertThat(withoutList.getBody().message()).contains("未知");
    }

    @Test
    @DisplayName("Accept 满足不了：406，body 不再是空的，且说明该路径只提供什么")
    void notAcceptableAlwaysCarriesBody() {
        ResponseEntity<byte[]> withList = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));
        ResponseEntity<byte[]> withoutList = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException("无法协商"));

        String withListBody = new String(withList.getBody(), StandardCharsets.UTF_8);
        String withoutListBody = new String(withoutList.getBody(), StandardCharsets.UTF_8);

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(withList.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(withListBody).contains("not-acceptable").contains("text/plain");
        assertThat(withoutList.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(withoutListBody).contains("not-acceptable").contains("未知");
    }
}