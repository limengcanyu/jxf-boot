package org.asura.ai.alibaba.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 业务异常的四个工厂方法。
 *
 * <p>{@code code} 就是最终要返回的 HTTP 状态码，所以"哪个工厂给哪个码"必须固定：
 * 图片/语音这类占位接口用 501，绝不能退化成 200 或 500。</p>
 */
class BusinessExceptionTest {

    @Test
    @DisplayName("四个工厂各自对应 400 / 404 / 501 / 503")
    void factoriesCarryHttpCodes() {
        assertThat(BusinessException.badRequest("参数错").getCode()).isEqualTo(400);
        assertThat(BusinessException.notFound("没找到").getCode()).isEqualTo(404);
        assertThat(BusinessException.notImplemented("没接").getCode()).isEqualTo(501);
        assertThat(BusinessException.unavailable("上游挂了").getCode()).isEqualTo(503);
    }

    @Test
    @DisplayName("消息原样带出，便于直接展示给调用方")
    void keepsMessage() {
        BusinessException ex = new BusinessException(418, "我是茶壶");

        assertThat(ex.getCode()).isEqualTo(418);
        assertThat(ex).hasMessage("我是茶壶");
    }
}