package org.asura.multi.datasource.transaction.controller;

import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到状态码的映射，纯单元。
 *
 * <p>这里的重点是顺序：{@link DuplicateKeyException} 是 {@link DataIntegrityViolationException}
 * 的子类，Spring 解析 {@code @ExceptionHandler} 时按最近的血缘匹配，写成两个独立方法就够了；
 * 但一旦有人把 409 那一条删掉，重复创建会悄悄变成 400——所以两个方法都要有用例钉住。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("资源不存在 → 404，而不是 500")
    void resourceNotFoundIs404() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleNotFound(new ResourceNotFoundException("薪资项不存在：NOPE"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(res.getBody()).containsEntry("error", "薪资项不存在：NOPE");
    }

    @Test
    @DisplayName("参数不合法 → 400")
    void illegalArgumentIs400() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleIllegalArgument(new IllegalArgumentException("itemCode 长度不能超过 20，实际 30"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "itemCode 长度不能超过 20，实际 30");
    }

    @Test
    @DisplayName("唯一键冲突 → 409，不能退化成 400")
    void duplicateKeyIsConflict() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleDuplicate(new DuplicateKeyException("Duplicate entry 'X' for key 'uk'"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).containsEntry("error", "记录已存在，不能重复创建");
    }

    @Test
    @DisplayName("其它完整性错误 → 400，并带出数据库原话方便定位列")
    void otherIntegrityViolationIs400() {
        ResponseEntity<Map<String, Object>> res = handler.handleIntegrity(
                new DataIntegrityViolationException("insert failed",
                        new RuntimeException("Data too long for column 'item_name' at row 1")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "Data too long for column 'item_name' at row 1");
    }

    @Test
    @DisplayName("cause 自身没有 message 时也要有兜底文案")
    void integrityViolationWithMessagelessCauseFallsBack() {
        ResponseEntity<Map<String, Object>> res = handler.handleIntegrity(
                new DataIntegrityViolationException("insert failed", new RuntimeException((String) null)));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "数据不满足约束");
    }

    @Test
    @DisplayName("完整性错误没有 cause 时给一句兜底话，不能把 null 塞进响应体")
    void integrityViolationWithoutCauseStillHasMessage() {
        ResponseEntity<Map<String, Object>> res =
                handler.handleIntegrity(new DataIntegrityViolationException("insert failed"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "insert failed");
    }
    @Test
    @DisplayName("业务执行到一半失败 → 500，且只回固定话术，不漏内部细节")
    void illegalStateIs500WithoutLeakingDetails() {
        ResponseEntity<Map<String, Object>> res = handler.handleIllegalState(
                new IllegalStateException("模拟业务失败：两个库都写了，现在回滚"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(res.getBody()).containsEntry("error", "处理失败，相关写入已全部回滚，请整单重试");
        assertThat(res.getBody().get("error").toString()).doesNotContain("模拟业务失败");
    }
}
