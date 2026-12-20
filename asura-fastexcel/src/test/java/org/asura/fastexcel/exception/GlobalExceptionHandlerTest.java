package org.asura.fastexcel.exception;

import cn.idev.excel.exception.ExcelAnalysisException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 这里的关键不是"返回了 Map"，而是**状态码和文案必须成对**：
 * 调用方错误（400/413/404）与服务器故障（500）混在一起，前端就没法区分"改一改重试"还是"找后端"。
 * 同时钉住兜底分支不回显内部异常消息。
 */
@DisplayName("GlobalExceptionHandler：状态码与文案成对")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("参数/模板/校验类错误 → 400，消息原样回显（那是给用户看的）")
    void badRequestCarriesMessage() {
        Map<String, Object> body = handler.handleBadRequest(new ExcelImportException("Excel 缺少必填固定列：备注"));

        assertThat(body).containsEntry("code", 400)
                .containsEntry("msg", "Excel 缺少必填固定列：备注");
        assertThat(statusOf("handleBadRequest", IllegalArgumentException.class)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("POI 的英文内部消息直接冒到处理器时也只回固定文案")
    void poiMessageOnBadRequestIsReplaced() {
        Map<String, Object> body = handler.handleBadRequest(new IllegalArgumentException(
                "No valid entries or contents found, this is not a valid OOXML (Office Open XML) file"));

        assertThat(body).containsEntry("code", 400);
        assertThat(body.get("msg").toString()).contains("无法解析 Excel 文件").doesNotContain("OOXML");
    }

    @Test
    @DisplayName("超过上传大小 → 413，回固定文案")
    void tooLargeIs413() {
        Map<String, Object> body = handler.handleTooLarge(new MaxUploadSizeExceededException(1024));

        assertThat(body).containsEntry("code", 413)
                .containsEntry("msg", "上传文件超过大小限制");
        assertThat(statusOf("handleTooLarge", MaxUploadSizeExceededException.class))
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @Test
    @DisplayName("路径不存在 → 404，不能掉进兜底变 500")
    void notFoundIs404() {
        Map<String, Object> body = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "/api/nope"));

        assertThat(body).containsEntry("code", 404);
        assertThat(body.get("msg").toString()).contains("接口不存在").contains("/api/nope");
        assertThat(statusOf("handleNotFound", NoResourceFoundException.class)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("不是 multipart 却调导入接口 → 400（改造前是 500）")
    void notMultipartIsBadRequest() {
        Map<String, Object> body = handler.handleNotMultipart(
                new MultipartException("Current request is not a multipart request"));

        assertThat(body).containsEntry("code", 400);
        assertThat(body.get("msg").toString()).contains("multipart/form-data");
        assertThat(statusOf("handleNotMultipart", MultipartException.class)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("multipart 里少了 file → 400 并点名字段（改造前是 500）")
    void missingPartIsBadRequest() {
        Map<String, Object> body = handler.handleMissingPart(new MissingServletRequestPartException("file"));

        assertThat(body).containsEntry("code", 400)
                .containsEntry("msg", "缺少必要参数：file");
        assertThat(statusOf("handleMissingPart", MissingServletRequestPartException.class))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("方法写错 → 405 并列出支持的方法（改造前是 500）")
    void wrongMethodIsNotAllowed() {
        Map<String, Object> body = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("POST")));

        assertThat(body).containsEntry("code", 405);
        assertThat(body.get("msg").toString()).contains("POST");
        assertThat(statusOf("handleMethodNotSupported", HttpRequestMethodNotSupportedException.class))
                .isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    @DisplayName("404 文案补回前导斜杠；已经带斜杠时不拼成双斜杠")
    void notFoundPathNormalisesSlash() {
        Map<String, Object> body = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/excel/nope"));

        assertThat(body.get("msg")).isEqualTo("接口不存在：/api/excel/nope");
    }

    @Test
    @DisplayName("兜底 500 只回固定文案，不把内部异常消息送给调用方")
    void unexpectedHidesInternalMessage() {
        Map<String, Object> body = handler.handleUnexpected(new IllegalStateException("数据库连接串 jdbc:mysql://x"));

        assertThat(body).containsEntry("code", 500)
                .containsEntry("msg", "服务器内部错误，请查看服务端日志");
        assertThat(body.get("msg").toString()).doesNotContain("jdbc:mysql");
        assertThat(statusOf("handleUnexpected", RuntimeException.class)).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("损坏/截断/加密的 xlsx → 400，而不是 500「服务器内部错误」")
    void unreadableExcelIsBadRequest() {
        Map<String, Object> body = handler.handleUnreadableExcel(
                new ExcelAnalysisException("read failed", new java.io.IOException("unexpected end of stream")));

        assertThat(body).containsEntry("code", 400);
        assertThat(body.get("msg").toString())
                .contains("无法解析 Excel 文件")
                .contains("损坏");
        assertThat(statusOf("handleUnreadableExcel", ExcelAnalysisException.class))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("解析时我们自己抛的 ExcelImportException 被包了一层，也要把原消息透出来")
    void wrappedImportErrorKeepsMessage() {
        ExcelImportException original = new ExcelImportException("Excel 缺少必填固定列：阶段");
        ExcelAnalysisException wrapped = new ExcelAnalysisException("invoke failed",
                new IllegalStateException("holder", original));

        Map<String, Object> body = handler.handleUnreadableExcel(wrapped);

        assertThat(body).containsEntry("code", 400).containsEntry("msg", "Excel 缺少必填固定列：阶段");
    }

    @Test
    @DisplayName("POI 的内部英文消息不能透给用户（它也是 IllegalArgumentException）")
    void poiInternalMessageIsNotLeaked() {
        IllegalArgumentException poi = new IllegalArgumentException(
                "No valid entries or contents found, this is not a valid OOXML (Office Open XML) file");

        Map<String, Object> body = handler.handleUnreadableExcel(
                new ExcelAnalysisException("read failed", poi));

        assertThat(body).containsEntry("code", 400);
        assertThat(body.get("msg").toString())
                .contains("无法解析 Excel 文件")
                .doesNotContain("OOXML");
    }

    private static HttpStatus statusOf(String method, Class<?> parameter) {
        try {
            ResponseStatus annotation = GlobalExceptionHandler.class
                    .getMethod(method, parameter)
                    .getAnnotation(ResponseStatus.class);
            assertThat(annotation).as("%s 必须声明 @ResponseStatus，否则一律按 200 返回", method).isNotNull();
            return annotation.value();
        } catch (NoSuchMethodException e) {
            throw new AssertionError("处理器方法改名了：" + method, e);
        }
    }

}