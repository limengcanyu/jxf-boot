package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.AsyncErrorResponse;
import org.asura.completablefuture.exception.AsyncTaskException;
import org.asura.completablefuture.exception.AsyncTimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 失败状态码：超时是 504（网关超时），下游报错是 502（上游坏了），都不能冒成 500。
 */
class AsyncExceptionHandlerTest {

    private final AsyncExceptionHandler handler = new AsyncExceptionHandler();

    @Test
    @DisplayName("超时映射成 504，错误码可被调用方识别")
    void timeoutBecomesGatewayTimeout() {
        ResponseEntity<AsyncErrorResponse> response =
                handler.onTimeout(new AsyncTimeoutException("parallel 超时：PT2S", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("ASYNC_TIMEOUT");
        assertThat(response.getBody().message()).contains("PT2S");
    }

    @Test
    @DisplayName("下游失败映射成 502，保留原始说明")
    void taskFailureBecomesBadGateway() {
        ResponseEntity<AsyncErrorResponse> response = handler.onTaskFailure(
                new AsyncTaskException("parallel 失败：库存服务不可用", new IllegalStateException("503")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("ASYNC_TASK_FAILED");
        assertThat(response.getBody().message()).contains("库存服务不可用");
    }
}
