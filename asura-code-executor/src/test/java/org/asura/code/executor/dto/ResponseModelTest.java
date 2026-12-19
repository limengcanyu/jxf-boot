package org.asura.code.executor.dto;

import org.asura.code.executor.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一响应体与业务异常：都是纯数据，但字段语义一旦改错就是接口契约变更。
 */
@DisplayName("ResultDTO / BusinessException")
class ResponseModelTest {

    @Test
    @DisplayName("success 固定 200，并且每次都带一个新的 requestId")
    void successCarriesRequestId() {
        ResultDTO<String> first = ResultDTO.success("data");
        ResultDTO<String> second = ResultDTO.success("data");

        assertThat(first.code()).isEqualTo(200);
        assertThat(first.msg()).isEqualTo("操作成功");
        assertThat(first.data()).isEqualTo("data");
        assertThat(first.requestId()).hasSize(32);
        assertThat(first.timestamp()).isPositive();
        assertThat(first.requestId()).as("requestId 必须是每次请求唯一，用来串日志").isNotEqualTo(second.requestId());
    }

    @Test
    @DisplayName("fail 是 500 + 原文案，data 为空")
    void failIsFiveHundred() {
        ResultDTO<Void> result = ResultDTO.fail("出错了");

        assertThat(result.code()).isEqualTo(500);
        assertThat(result.msg()).isEqualTo("出错了");
        assertThat(result.data()).isNull();
    }

    @Test
    @DisplayName("of 可以给任意业务码，requestId 与时间戳照样补齐")
    void ofKeepsGivenCode() {
        ResultDTO<String> result = ResultDTO.of(400, "参数不合法", null);

        assertThat(result.code()).isEqualTo(400);
        assertThat(result.data()).isNull();
        assertThat(result.requestId()).isNotBlank();
        assertThat(result.timestamp()).isPositive();
    }

    @Test
    @DisplayName("业务异常：单参默认 500，双参可指定业务码，三参保留 cause")
    void businessExceptionConstructors() {
        BusinessException defaultCode = new BusinessException("失败");
        BusinessException customCode = new BusinessException("参数问题", 400);
        IllegalArgumentException cause = new IllegalArgumentException("bad");
        BusinessException withCause = new BusinessException("包装", cause);

        assertThat(defaultCode.getCode()).isEqualTo(500);
        assertThat(customCode.getCode()).isEqualTo(400);
        assertThat(customCode.getMessage()).isEqualTo("参数问题");
        assertThat(withCause.getCode()).isEqualTo(500);
        assertThat(withCause.getCause()).isSameAs(cause);
        assertThat(defaultCode).isInstanceOf(RuntimeException.class);
    }
}