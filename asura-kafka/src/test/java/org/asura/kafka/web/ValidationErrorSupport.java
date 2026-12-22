package org.asura.kafka.web;

import java.lang.reflect.Method;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;

/**
 * 构造一个真实的 {@link MethodArgumentNotValidException}。
 *
 * <p>假对象拼不出来：这个异常的 {@code getBindingResult()} 会被处理器直接读，
 * 用 Mockito mock 只会把被测代码的分支绕过去，测了个寂寞。
 */
final class ValidationErrorSupport {

    private ValidationErrorSupport() {
    }

    static MethodArgumentNotValidException oneFieldError(String field, String message) {
        // 必须是真实带该属性的对象：rejectValue 会去读属性值，Object 上读不到就直接抛
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new org.asura.kafka.web.dto.CreateOrderEventRequest(null, "item", 1, java.math.BigDecimal.ONE),
                "request");
        binding.rejectValue(field, "invalid", message);

        Method method;
        try {
            method = Sample.class.getDeclaredMethod("handle", Object.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        return new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);
    }

    /** 字段错误但没有 message：处理器要退回「不合法」而不是把 null 拼进文档。 */
    static MethodArgumentNotValidException fieldErrorWithoutMessage(String field) {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new org.asura.kafka.web.dto.CreateOrderEventRequest(null, "item", 1, java.math.BigDecimal.ONE),
                "request");
        binding.rejectValue(field, "invalid", null);

        Method method;
        try {
            method = Sample.class.getDeclaredMethod("handle", Object.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        return new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);
    }

    static MethodArgumentNotValidException globalError(String message) {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new org.asura.kafka.web.dto.CreateOrderEventRequest(null, "item", 1, java.math.BigDecimal.ONE),
                "request");
        binding.reject("invalid", message);

        Method method;
        try {
            method = Sample.class.getDeclaredMethod("handle", Object.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        return new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);
    }

    @SuppressWarnings("unused")
    private static final class Sample {
        void handle(Object body) {
            // 只为了拿到一个合法的 MethodParameter
        }
    }
}