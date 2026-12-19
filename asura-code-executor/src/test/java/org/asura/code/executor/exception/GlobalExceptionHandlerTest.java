package org.asura.code.executor.exception;

import org.asura.code.executor.dto.ResultDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 每类异常要同时定两件事：响应体里的业务码、HTTP 状态码。
 *
 * <p>最容易出错的是兜底那条——原来把 {@code e.getMessage()} 原样回给调用方，
 * 等于把内部类名、SQL、文件路径送给外部。现在只回一个 requestId，
 * 断言的重点就是"异常消息一个字都不能出现在响应里"。
 */
@DisplayName("GlobalExceptionHandler：业务码与状态码")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("业务异常用自带的业务码，HTTP 仍走 200")
    void businessExceptionKeepsItsOwnCode() {
        ResultDTO<Void> result = handler.handleBusinessException(new BusinessException("库存不足", 409));

        assertThat(result.code()).isEqualTo(409);
        assertThat(result.msg()).isEqualTo("库存不足");
        assertThat(result.data()).isNull();
        assertThat(result.requestId()).hasSize(32);
    }

    @Test
    @DisplayName("业务异常默认 500：不指定时不要假装成参数错误")
    void businessExceptionDefaultsTo500() {
        ResultDTO<Void> result = handler.handleBusinessException(new BusinessException("内部业务失败"));

        assertThat(result.code()).isEqualTo(500);
    }

    @Test
    @DisplayName("安全异常 403")
    void securityExceptionIsForbidden() {
        ResultDTO<Void> result = handler.handleSecurityException(new SecurityException("越权访问"));

        assertThat(result.code()).isEqualTo(403);
        assertThat(result.msg()).isEqualTo("越权访问");
    }

    @Test
    @DisplayName("上传超限 413，文案不写死具体上限（上限在 multipart 配置里）")
    void uploadSizeExceededIsPayloadTooLarge() {
        ResultDTO<Void> result = handler.handleMaxUploadSizeExceededException(new MaxUploadSizeExceededException(1024));

        assertThat(result.code()).isEqualTo(413);
        assertThat(result.msg()).isEqualTo("上传文件超过大小限制");
    }

    @Test
    @DisplayName("参数异常 400，保留原始消息方便调用方定位")
    void illegalArgumentIsBadRequest() {
        ResultDTO<Void> result = handler.handleIllegalArgumentException(
                new IllegalArgumentException("无效的Java文件名：a.txt"));

        assertThat(result.code()).isEqualTo(400);
        assertThat(result.msg()).contains("无效的Java文件名");
    }

    @Test
    @DisplayName("路径不存在 404：开关关闭时执行接口没有映射，不能掉进兜底变 500")
    void missingResourceIsNotFound() {
        ResultDTO<Void> result = handler.handleNotFound(new NoResourceFoundException(
                HttpMethod.POST, "/api/java/execute/code", "api/java/execute/code"));

        assertThat(result.code()).isEqualTo(404);
        assertThat(result.msg()).contains("未开启").contains("api/java/execute/code");
    }

    @Test
    @DisplayName("兜底只回 requestId，异常消息一个字都不外泄")
    void fallbackHidesInternalDetail() {
        String secret = "表 t_order 不存在，SQL: select * from t_order";

        ResultDTO<Void> result = handler.handleException(new IllegalStateException(secret));

        assertThat(result.code()).isEqualTo(500);
        assertThat(result.msg()).as("兜底文案必须是人话，不能带内部细节").doesNotContain("t_order").contains("requestId");
        assertThat(result.requestId()).isNotBlank().hasSize(32);
        assertThat(result.timestamp()).isPositive();
    }
}