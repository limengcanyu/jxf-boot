package org.asura.fastexcel.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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
        Map<String, Object> body = handler.handleBadRequest(new IllegalArgumentException("Excel 缺少必填固定列：备注"));

        assertThat(body).containsEntry("code", 400)
                .containsEntry("msg", "Excel 缺少必填固定列：备注");
        assertThat(statusOf("handleBadRequest", IllegalArgumentException.class)).isEqualTo(HttpStatus.BAD_REQUEST);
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
    @DisplayName("兜底 500 只回固定文案，不把内部异常消息送给调用方")
    void unexpectedHidesInternalMessage() {
        Map<String, Object> body = handler.handleUnexpected(new IllegalStateException("数据库连接串 jdbc:mysql://x"));

        assertThat(body).containsEntry("code", 500)
                .containsEntry("msg", "服务器内部错误，请查看服务端日志");
        assertThat(body.get("msg").toString()).doesNotContain("jdbc:mysql");
        assertThat(statusOf("handleUnexpected", Exception.class)).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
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