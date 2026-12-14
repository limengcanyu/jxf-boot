package org.asura.skywalking.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 业务异常。
 *
 * <p>整改前这里有两个"看起来没事、其实会串味"的问题：自己声明 {@code message} 字段遮蔽
 * {@code Throwable#getMessage()}，以及一个默认 {@code code=-1} 的构造器。现在统一走
 * {@code (int code, String message)}，四类工厂各自对应一个合法 HTTP 状态码——把工厂方法写反
 * 不会编译报错，只会让前端把 404 当参数错处理，所以逐个断言。
 */
class BusinessExceptionTest {

    @Test
    @DisplayName("badRequest：400 + 原始消息")
    void badRequest() {
        BusinessException exception = BusinessException.badRequest("参数不合法");

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).isEqualTo("参数不合法");
    }

    @Test
    @DisplayName("notFound：404，消息按「资源名不存在，ID: x」拼装")
    void notFound() {
        BusinessException exception = BusinessException.notFound("用户", 7L);

        assertThat(exception.getCode()).isEqualTo(404);
        assertThat(exception.getMessage()).isEqualTo("用户不存在，ID: 7");
    }

    @Test
    @DisplayName("duplicate：400，消息按「字段已存在: value」拼装")
    void duplicate() {
        BusinessException exception = BusinessException.duplicate("邮箱", "a@example.com");

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).isEqualTo("邮箱已存在: a@example.com");
    }

    @Test
    @DisplayName("internalError：500")
    void internalError() {
        BusinessException exception = BusinessException.internalError("异步任务执行失败");

        assertThat(exception.getCode()).isEqualTo(500);
        assertThat(exception.getMessage()).isEqualTo("异步任务执行失败");
        assertThat(exception.getCause()).isNull();
    }
}