package org.asura.fastexcel.exception;

import cn.idev.excel.exception.ExcelAnalysisException;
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
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 这里的关键不是"返回了 JSON"，而是三件事：
 * <ol>
 *   <li>状态码与文案成对：调用方错误（400/404/405/406/413/415）与服务器故障（500）不能混；</li>
 *   <li>形状唯一：所有错误的 body 都是 {@code {"code":…,"msg":…}}，且 Content-Type 都是 JSON——
 *       返回 {@code Map} 时错误响应自己要走内容协商，{@code Accept: application/xml} 会写出空 body，
 *       {@code Accept: text/html} 会写出 Boot 的 Whitelabel HTML 页；</li>
 *   <li>兜底分支不回显内部异常消息，也不把框架的英文原文端给调用方。</li>
 * </ol>
 */
@DisplayName("GlobalExceptionHandler：状态码、文案、形状三者成对")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("参数/模板/校验类错误 → 400，消息原样回显（那是给用户看的）")
    void badRequestCarriesMessage() {
        ResponseEntity<byte[]> response = handler.handleBadRequest(new ExcelImportException("Excel 缺少必填固定列：备注"));

        assertEnvelope(response, HttpStatus.BAD_REQUEST,
                "{\"code\":400,\"msg\":\"Excel 缺少必填固定列：备注\"}");
    }

    @Test
    @DisplayName("POI 的英文内部消息直接冒到处理器时也只回固定文案")
    void poiMessageOnBadRequestIsReplaced() {
        ResponseEntity<byte[]> response = handler.handleBadRequest(new IllegalArgumentException(
                "No valid entries or contents found, this is not a valid OOXML (Office Open XML) file"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(text(response)).doesNotContain("OOXML").contains("无法解析 Excel 文件");
    }

    @Test
    @DisplayName("超过上传大小 → 413")
    void tooLargeIs413() {
        assertEnvelope(handler.handleTooLarge(new MaxUploadSizeExceededException(1024)),
                HttpStatus.CONTENT_TOO_LARGE, "{\"code\":413,\"msg\":\"上传文件超过大小限制\"}");
    }

    @Test
    @DisplayName("路径不存在 → 404，补回前导斜杠")
    void notFoundIs404() {
        assertEnvelope(handler.handleNotFound(
                        new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/excel/nope")),
                HttpStatus.NOT_FOUND, "{\"code\":404,\"msg\":\"接口不存在：/api/excel/nope\"}");
    }

    @Test
    @DisplayName("路径已经带斜杠时不拼成双斜杠")
    void notFoundPathNormalisesSlash() {
        assertThat(text(handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "/api/excel/nope"))))
                .isEqualTo("{\"code\":404,\"msg\":\"接口不存在：/api/excel/nope\"}");
    }

    @Test
    @DisplayName("非 multipart 打导入接口 → 415 并说出收到的是什么（改造前是 400 + 英文原文）")
    void nonMultipartIs415() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/excel/uploadAndParseExcel");
        request.setContentType("application/json");

        assertEnvelope(handler.handleNotMultipart(
                        new MultipartException("Current request is not a multipart request"), request),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "{\"code\":415,\"msg\":\"该接口只接受 multipart/form-data（含 file 字段），收到的是：application/json\"}");
    }

    @Test
    @DisplayName("连 Content-Type 都没带 → 415，说清是没指定而不是给了个不认识的")
    void missingContentTypeIs415() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/excel/uploadAndParseExcel");

        assertEnvelope(handler.handleNotMultipart(new MultipartException("no multipart"), request),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "{\"code\":415,\"msg\":\"该接口只接受 multipart/form-data（含 file 字段），请求没有指定 Content-Type\"}");
    }

    @Test
    @DisplayName("确实是 multipart 但 body 解析不了 → 400，且不回显框架英文原文")
    void malformedMultipartIs400() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/excel/uploadAndParseExcel");
        request.setContentType("multipart/form-data; boundary=----broken");

        ResponseEntity<byte[]> response = handler.handleNotMultipart(
                new MultipartException("Failed to parse multipart servlet request"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(text(response))
                .contains("multipart 请求体无法解析")
                .doesNotContain("Failed to parse");
    }

    @Test
    @DisplayName("consumes 不匹配 → 415 并列出接口能接受的类型")
    void unsupportedMediaTypeIs415() {
        ResponseEntity<byte[]> response = handler.handleUnsupportedMediaType(
                new HttpMediaTypeNotSupportedException(MediaType.APPLICATION_XML,
                        List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(text(response)).contains("请求体类型不支持：application/xml")
                .contains("application/json");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406，并说出这个接口只产出什么（改造前是 500 + 空 body）")
    void notAcceptableIs406() {
        ResponseEntity<byte[]> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(text(response)).contains("Accept 无法满足").contains("application/json");
    }

    @Test
    @DisplayName("Accept 列表是空的（框架没用带参构造器）时也不能崩")
    void notAcceptableWithoutSupportedTypes() {
        ResponseEntity<byte[]> response = handler.handleNotAcceptable(
                new HttpMediaTypeNotAcceptableException("no match"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(text(response)).contains("未知");
    }

    @Test
    @DisplayName("multipart 里少了 file → 400 并点名字段")
    void missingPartIsBadRequest() {
        assertEnvelope(handler.handleMissingPart(new MissingServletRequestPartException("file")),
                HttpStatus.BAD_REQUEST, "{\"code\":400,\"msg\":\"缺少必要参数：file\"}");
    }

    @Test
    @DisplayName("方法写错 → 405 并列出支持的方法")
    void wrongMethodIsNotAllowed() {
        ResponseEntity<byte[]> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("GET", List.of("POST")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(text(response)).contains("\"code\":405").contains("POST");
    }

    @Test
    @DisplayName("兜底 500 只回固定文案，不把内部异常消息送给调用方")
    void unexpectedHidesInternalMessage() {
        assertEnvelope(handler.handleUnexpected(new IllegalStateException("数据库连接串 jdbc:mysql://x")),
                HttpStatus.INTERNAL_SERVER_ERROR,
                "{\"code\":500,\"msg\":\"服务器内部错误，请查看服务端日志\"}");
    }

    @Test
    @DisplayName("损坏/截断/加密的 xlsx → 400，而不是 500「服务器内部错误」")
    void unreadableExcelIsBadRequest() {
        ResponseEntity<byte[]> response = handler.handleUnreadableExcel(
                new ExcelAnalysisException("read failed", new java.io.IOException("unexpected end of stream")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(text(response)).contains("无法解析 Excel 文件").contains("损坏");
    }

    @Test
    @DisplayName("解析时我们自己抛的 ExcelImportException 被包了一层，也要把原消息透出来")
    void wrappedImportErrorKeepsMessage() {
        ExcelImportException original = new ExcelImportException("Excel 缺少必填固定列：阶段");
        ExcelAnalysisException wrapped = new ExcelAnalysisException("invoke failed",
                new IllegalStateException("holder", original));

        assertEnvelope(handler.handleUnreadableExcel(wrapped), HttpStatus.BAD_REQUEST,
                "{\"code\":400,\"msg\":\"Excel 缺少必填固定列：阶段\"}");
    }

    @Test
    @DisplayName("POI 的内部英文消息不能透给用户（它也是 IllegalArgumentException）")
    void poiInternalMessageIsNotLeaked() {
        IllegalArgumentException poi = new IllegalArgumentException(
                "No valid entries or contents found, this is not a valid OOXML (Office Open XML) file");

        ResponseEntity<byte[]> response = handler.handleUnreadableExcel(
                new ExcelAnalysisException("read failed", poi));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(text(response)).doesNotContain("OOXML").contains("无法解析 Excel 文件");
    }

    @Test
    @DisplayName("消息里有引号/反斜杠/换行时仍是合法 JSON（文件名带引号就会这样）")
    void messageIsEscaped() {
        ResponseEntity<byte[]> response = handler.handleBadRequest(
                new ExcelImportException("仅支持 Excel 文件，收到的是：a\"b\\c\n.xlsx"));

        assertThat(text(response)).isEqualTo(
                "{\"code\":400,\"msg\":\"仅支持 Excel 文件，收到的是：a\\\"b\\\\c\\n.xlsx\"}");
    }

    @Test
    @DisplayName("控制字符转成 \\uXXXX，不会把 JSON 弄坏")
    void controlCharactersAreEscaped() {
        assertThat(GlobalExceptionHandler.escapeJson("a\u0001b\u001fc")).isEqualTo("a\\u0001b\\u001fc");
        assertThat(GlobalExceptionHandler.escapeJson("a\rb\tc")).isEqualTo("a\\rb\\tc");
        assertThat(GlobalExceptionHandler.escapeJson(null)).isEmpty();
        assertThat(GlobalExceptionHandler.escapeJson("正常中文")).isEqualTo("正常中文");
    }


    @Test
    @DisplayName("Content-Type 是空白串时按「没指定」处理")
    void blankContentTypeIsTreatedAsMissing() {
        assertThat(GlobalExceptionHandler.declaredMediaType(null)).isNull();
        assertThat(GlobalExceptionHandler.declaredMediaType("   ")).isNull();
        assertThat(GlobalExceptionHandler.declaredMediaType("Multipart/Form-Data; boundary=----x"))
                .isEqualTo("multipart/form-data");
        // 分号正好落在 0 号位：`< 0` 改 `<= 0` 会把整串当"没有分号"，返回 "; charset=UTF-8" 而不是空主类型
        assertThat(GlobalExceptionHandler.declaredMediaType("; charset=UTF-8")).isEmpty();
    }

    private static String text(ResponseEntity<byte[]> response) {
        return new String(response.getBody(), StandardCharsets.UTF_8);
    }

    /** 状态码、Content-Type、body 三样一起断——它们是一套信封的三个面。 */
    private static void assertEnvelope(ResponseEntity<byte[]> response, HttpStatus status, String expectedBody) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(text(response)).isEqualTo(expectedBody);
    }
}