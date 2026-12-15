package org.asura.restful.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 业务异常的四个工厂与两个构造器。
 *
 * <p>四个工厂的 code 是"业务码即 HTTP 状态码"这条约定的唯一来源，
 * 漏掉一个就意味着某个分支退回 500；带 cause 的构造器用来保留底层异常栈。
 */
class BusinessExceptionTest {

    @Test
    @DisplayName("四个工厂分别对应 400/403/404/500")
    void factoriesMapToHttpCodes() {
        assertThat(BusinessException.badRequest("m").getCode()).isEqualTo(400);
        assertThat(BusinessException.forbidden("m").getCode()).isEqualTo(403);
        assertThat(BusinessException.notFound("m").getCode()).isEqualTo(404);
        assertThat(BusinessException.internalError("m").getCode()).isEqualTo(500);
    }

    @Test
    @DisplayName("带 cause 的构造器保留底层异常，便于日志定位")
    void keepsCause() {
        IllegalStateException cause = new IllegalStateException("底层原因");
        BusinessException e = new BusinessException(500, "上层消息", cause);

        assertThat(e.getCode()).isEqualTo(500);
        assertThat(e.getMessage()).isEqualTo("上层消息");
        assertThat(e).hasCause(cause);
    }
}