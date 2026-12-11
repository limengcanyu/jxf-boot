package org.asura.basic.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * 注入容器里的 {@link Validator}，而不是自己 {@code Validation.buildDefaultValidatorFactory()}——
 * 后者会绕过 Spring 配置的 {@code MessageInterpolator} 和 Locale。
 *
 * <p>整改点：方法声明了 {@code groups} 可变参数，实现里却调用 {@code validator.validate(object)}
 * 把分组整个丢掉。所以无论调用方传哪个组，校验的都是 Default 组——
 * {@link Person.Create} 这样的分组约束永远不会生效，而且不报错，静默失效。
 */
@Service
public class BeanValidatorImpl implements BeanValidator {

    private final Validator validator;

    public BeanValidatorImpl(Validator validator) {
        this.validator = validator;
    }

    @Override
    public <T> String validate(T object, Class<?>... groups) {
        if (object == null) {
            return "校验对象不能为空";
        }
        Set<ConstraintViolation<T>> violations = groups == null || groups.length == 0
                ? validator.validate(object)
                : validator.validate(object, groups);
        return violations.stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
    }
}
