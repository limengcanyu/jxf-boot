package org.asura.mybatis.plus.web.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 长度上限必须和 {@code db/schema.sql} 的列宽逐字对齐。
 * <p>
 * 少一层 {@code @Size} 的代价不是"少一条提示"：值会一路走到 MySQL，
 * 由驱动抛 {@code Data too long for column ...}，客户端拿到 500，
 * 而 message 里还带着整条 INSERT 语句和表结构。
 */
class RequestSizeValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("邮箱超过 128 字符：在 Bean Validation 这一层就拦住，不下发到库")
    void createUserEmailRespectsColumnWidth() {
        String tooLong = "a".repeat(64) + "@" + "b".repeat(60) + ".com";

        var violations = validator.validate(new CreateUserRequest("kate", 22, tooLong));

        assertThat(messagesOf(violations)).contains("邮箱最长 128 个字符");
    }

    @Test
    @DisplayName("更新邮箱同样有上限，不能靠新建那条闸")
    void updateUserEmailRespectsColumnWidth() {
        String tooLong = "a".repeat(64) + "@" + "b".repeat(60) + ".com";

        assertThat(messagesOf(validator.validate(new UpdateUserRequest(22, tooLong))))
                .contains("邮箱最长 128 个字符");
    }

    @Test
    @DisplayName("地址收货人 32、详细地址 200：与 t_address 列宽一致")
    void addressFieldsRespectColumnWidths() {
        var receiverTooLong = validator.validate(new CreateAddressRequest("名".repeat(33), "13800138000", "x"));
        assertThat(messagesOf(receiverTooLong)).contains("收货人最长 32 个字符");

        var detailTooLong = validator.validate(new CreateAddressRequest("张三", "13800138000", "地".repeat(201)));
        assertThat(messagesOf(detailTooLong)).contains("详细地址最长 200 个字符");

        var exactlyAtLimit = validator.validate(
                new CreateAddressRequest("名".repeat(32), "13800138000", "地".repeat(200)));
        assertThat(exactlyAtLimit).isEmpty();
    }

    private static String messagesOf(java.util.Set<? extends jakarta.validation.ConstraintViolation<?>> violations) {
        return violations.stream()
                .map(jakarta.validation.ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
    }
}
