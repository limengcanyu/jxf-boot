package org.asura.hutool.exception;

import org.asura.hutool.dto.ApiErrorResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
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
 * <p>两条是这轮补的真缺陷：404/405 原来落到 Spring 默认响应（`{timestamp,status,error,path}`，`error` 还是英文），
 * 406 原来 body 是空的——客户端只看到状态码，没有一句能说明为什么。
 *
 * <p>415 在这里打不出来（所有接口都是 GET、无请求体），但它属于"迟早会用到"的出口，形状由单测钉住。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("业务参数错：400，原样透出中文消息")
    void illegalArgumentIsBadRequest() {
        ResponseEntity<ApiErrorResponse> res = handler.handleBadRequest(
                new IllegalArgumentException("mobile 不是合法的中国大陆手机号"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody().error()).isEqualTo("bad-request");
        assertThat(res.getBody().message()).isEqualTo("mobile 不是合法的中国大陆手机号");
    }

    @Test
    @DisplayName("少传参数：400，并点名是哪一个")
    void missingParameterNamesTheParameter() {
        ResponseEntity<ApiErrorResponse> res =
                handler.handleMissingParameter(new MissingServletRequestParameterException("mobile", "String"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody().message()).isEqualTo("缺少必填参数: mobile");
    }

    @Test
    @DisplayName("路径不存在：404，带前导斜杠与否、空白、null 都归一")
    void notFoundNormalizesPath() {
        ResponseEntity<ApiErrorResponse> absolute = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ResponseEntity<ApiErrorResponse> relative = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));
        ResponseEntity<ApiErrorResponse> blank = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", ""));

        NoResourceFoundException nullPath = mock(NoResourceFoundException.class);
        when(nullPath.getResourcePath()).thenReturn(null);

        assertThat(absolute.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(absolute.getBody().error()).isEqualTo("not-found");
        assertThat(absolute.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(relative.getBody().message()).isEqualTo("资源不存在：/api/nope");
        assertThat(blank.getBody().message()).isEqualTo("资源不存在：/");
        assertThat(handler.handleNotFound(nullPath).getBody().message()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("方法不对：405，点名收到的方法并列出支持哪些；列表缺失时写未知")
    void methodNotSupportedListsSupportedMethods() {
        ResponseEntity<ApiErrorResponse> withList = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")));

        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");
        when(noList.getSupportedHttpMethods()).thenReturn(null);

        HttpRequestMethodNotSupportedException emptyList = mock(HttpRequestMethodNotSupportedException.class);
        when(emptyList.getMethod()).thenReturn("DELETE");
        when(emptyList.getSupportedHttpMethods()).thenReturn(Set.of());

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(withList.getBody().error()).isEqualTo("method-not-allowed");
        assertThat(withList.getBody().message()).contains("POST").contains("[GET]");
        assertThat(handler.handleMethodNotSupported(noList).getBody().message())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
        assertThat(handler.handleMethodNotSupported(emptyList).getBody().message())
                .isEqualTo("请求方法不支持：DELETE，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不对：415，点名收到的类型并列出接受哪些；空列表写未知")
    void mediaTypeNotSupportedListsAcceptedTypes() {
        ResponseEntity<ApiErrorResponse> withList = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));
        ResponseEntity<ApiErrorResponse> withoutList = handler.handleMediaTypeNotSupported(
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
        assertThat(withListBody).contains("not-acceptable").contains("text/plain");
        assertThat(withoutList.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(withoutListBody).contains("not-acceptable").contains("未知");
    }
}
