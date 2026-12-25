package org.asura.code.executor.exception;

import org.asura.code.executor.dto.ResultDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 每类异常要同时定三件事：HTTP 状态码、响应体里的业务码、以及两者是否相等。
 *
 * <p>两条最容易出错的：兜底那条原来把 {@code e.getMessage()} 原样回给调用方（类名、SQL、路径全在里面），
 * 现在只回 requestId；业务异常原来 HTTP 一律 200，与"缺参数就 400"的框架分支对立，
 * 前端按状态码分支会把失败当成功——现在 HTTP 状态码跟着业务码走。
 *
 * <p>另外每条都断 {@code Content-Type} 是 {@code application/json}：不显式指定时，
 * 错误响应自己要走内容协商，{@code Accept: application/xml} 会返回**空 body**。
 */
@DisplayName("GlobalExceptionHandler：状态码、业务码、形状三者一致")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("业务异常：HTTP 状态码跟着业务码走（改造前 HTTP 一律 200）")
    void businessExceptionKeepsItsOwnCode() {
        ResponseEntity<ResultDTO<Void>> response =
                handler.handleBusinessException(new BusinessException("库存不足", 409));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        ResultDTO<Void> result = response.getBody();
        assertThat(result.code()).isEqualTo(409);
        assertThat(result.msg()).isEqualTo("库存不足");
        assertThat(result.data()).isNull();
        assertThat(result.requestId()).hasSize(32);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("业务异常默认 500：不指定时不要假装成参数错误")
    void businessExceptionDefaultsTo500() {
        ResponseEntity<ResultDTO<Void>> response =
                handler.handleBusinessException(new BusinessException("内部业务失败"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo(500);
    }

    @Test
    @DisplayName("业务码不是合法 HTTP 状态码时按 500，不悄悄回 200")
    void unknownBusinessCodeFallsBackTo500() {
        assertThat(GlobalExceptionHandler.statusOf(200)).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(GlobalExceptionHandler.statusOf(999)).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(GlobalExceptionHandler.statusOf(404)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("400 就是 400：`code < 400` 改成 `<= 400` 会把唯一的 4xx 边界码吞成 500")
    void badRequestCodeIsKeptAsIs() {
        assertThat(GlobalExceptionHandler.statusOf(400)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(GlobalExceptionHandler.statusOf(401)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("安全异常 403")
    void securityExceptionIsForbidden() {
        ResponseEntity<ResultDTO<Void>> response =
                handler.handleSecurityException(new SecurityException("越权访问"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody().code()).isEqualTo(403);
        assertThat(response.getBody().msg()).isEqualTo("越权访问");
    }

    @Test
    @DisplayName("上传超限 413，文案不写死具体上限（上限在 multipart 配置里）")
    void uploadSizeExceededIsPayloadTooLarge() {
        ResponseEntity<ResultDTO<Void>> response =
                handler.handleMaxUploadSizeExceededException(new MaxUploadSizeExceededException(1024));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody().code()).isEqualTo(413);
        assertThat(response.getBody().msg()).isEqualTo("上传文件超过大小限制");
    }

    @Test
    @DisplayName("参数异常 400，保留原始消息方便调用方定位")
    void illegalArgumentIsBadRequest() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleIllegalArgumentException(
                new IllegalArgumentException("无效的Java文件名：a.txt"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).contains("无效的Java文件名");
    }

    @Test
    @DisplayName("路径不存在 404：开关关闭时执行接口没有映射，不能掉进兜底变 500")
    void missingResourceIsNotFound() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleNotFound(new NoResourceFoundException(
                HttpMethod.POST, "/api/java/execute/code", "api/java/execute/code"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().msg()).contains("未开启").contains("api/java/execute/code");
    }

    @Test
    @DisplayName("缺必填参数 400 并点名参数（改造前是 500）")
    void missingParameterIsBadRequest() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleMissingParameter(
                new MissingServletRequestParameterException("javaCode", "String"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("缺少必要参数：javaCode");
    }

    @Test
    @DisplayName("拿 JSON 打上传接口 → 415 并说出收到的是什么（改造前是 400 + 框架英文原文）")
    void nonMultipartRequestIs415() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/java/execute/upload");
        request.setContentType("application/json");

        ResponseEntity<ResultDTO<Void>> response = handler.handleNotMultipart(
                new MultipartException("Current request is not a multipart request"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().code()).isEqualTo(415);
        assertThat(response.getBody().msg())
                .contains("收到的是：application/json")
                .doesNotContain("Current request is not a multipart request");
    }

    @Test
    @DisplayName("连 Content-Type 都没带 → 415，说清是没指定")
    void missingContentTypeIs415() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/java/execute/upload");

        ResponseEntity<ResultDTO<Void>> response = handler.handleNotMultipart(
                new MultipartException("no multipart"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().msg()).contains("请求没有指定 Content-Type");
    }

    @Test
    @DisplayName("确实是 multipart 但 body 解析不了 → 400，且不回显框架英文原文")
    void malformedMultipartIs400() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/java/execute/upload");
        request.setContentType("multipart/form-data; boundary=----broken");

        ResponseEntity<ResultDTO<Void>> response = handler.handleNotMultipart(
                new MultipartException("Failed to parse multipart servlet request"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg())
                .contains("multipart 请求体无法解析")
                .doesNotContain("Failed to parse");
    }

    @Test
    @DisplayName("consumes 不匹配 → 415 并列出接口能接受的类型")
    void unsupportedMediaTypeIs415() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleUnsupportedMediaType(
                new HttpMediaTypeNotSupportedException(MediaType.APPLICATION_XML,
                        List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().msg()).contains("application/xml").contains("application/json");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且 body 有内容（改造前是 406 + 空 body）")
    void notAcceptableIs406() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getBody().code()).isEqualTo(406);
        assertThat(response.getBody().msg()).contains("Accept 无法满足").contains("application/json");
    }

    @Test
    @DisplayName("Accept 支持列表为空时也不能崩")
    void notAcceptableWithoutSupportedTypes() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException("no match"));

        assertThat(response.getBody().msg()).contains("未知");
    }

    @Test
    @DisplayName("multipart 里少了 file 字段 → 400 并点名字段")
    void missingPartIsBadRequest() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleMissingPart(
                new MissingServletRequestPartException("file"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().msg()).isEqualTo("缺少必要参数：file");
    }

    @Test
    @DisplayName("方法写错 405 并列出支持的方法（改造前是 500）")
    void wrongMethodIsNotAllowed() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("POST")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().msg()).contains("POST");
    }

    @Test
    @DisplayName("404 文案里的路径补回前导斜杠：getResourcePath() 给的是 api/xxx 形态")
    void notFoundPathKeepsLeadingSlash() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleNotFound(new NoResourceFoundException(
                HttpMethod.GET, "/api/nope", "api/nope"));

        assertThat(response.getBody().msg()).contains("/api/nope").doesNotContain("：api/nope");
    }

    @Test
    @DisplayName("已带前导斜杠的资源路径不要拼成双斜杠")
    void notFoundPathAlreadyWithSlashIsKept() {
        ResponseEntity<ResultDTO<Void>> response = handler.handleNotFound(new NoResourceFoundException(
                HttpMethod.GET, "/api/nope", "/api/nope"));

        assertThat(response.getBody().msg()).isEqualTo("接口不存在或未开启：/api/nope");
    }

    @Test
    @DisplayName("兜底只回 requestId，异常消息一个字都不外泄")
    void fallbackHidesInternalDetail() {
        String secret = "表 t_order 不存在，SQL: select * from t_order";

        ResponseEntity<ResultDTO<Void>> response = handler.handleException(new IllegalStateException(secret));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ResultDTO<Void> result = response.getBody();
        assertThat(result.code()).isEqualTo(500);
        assertThat(result.msg()).as("兜底文案必须是人话，不能带内部细节").doesNotContain("t_order").contains("requestId");
        assertThat(result.requestId()).isNotBlank().hasSize(32);
        assertThat(result.timestamp()).isPositive();
    }

    @Test
    @DisplayName("Content-Type 是空白串时按「没指定」处理，不能回显一个空类型")
    void blankContentTypeIsTreatedAsMissing() {
        assertThat(GlobalExceptionHandler.declaredMediaType(null)).isNull();
        assertThat(GlobalExceptionHandler.declaredMediaType("   ")).isNull();
        assertThat(GlobalExceptionHandler.declaredMediaType("Multipart/Form-Data; boundary=----x"))
                .as("带参数只要主类型，且统一小写")
                .isEqualTo("multipart/form-data");
    }

    @Test
    @DisplayName("以分号开头时主类型是空串：`semicolon < 0` 改成 `<= 0` 会把整串当成主类型")
    void contentTypeStartingWithSemicolonHasEmptyMainType() {
        assertThat(GlobalExceptionHandler.declaredMediaType("; charset=UTF-8"))
                .as("第一个字符就是分号，分号前没有任何主类型")
                .isEmpty();
    }
}
