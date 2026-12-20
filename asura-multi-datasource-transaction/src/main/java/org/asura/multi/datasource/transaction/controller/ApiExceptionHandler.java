package org.asura.multi.datasource.transaction.controller;

import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把业务异常翻成 HTTP 状态码。
 *
 * <p>没有这一层时，实测结果是：改名不存在的编码 → 500、itemCode 超过 {@code varchar(20)} → 500、
 * 重复编码 → 500。三种都是"客户端能自己处理"的错误，混在 500 里只会让人以为服务挂了。
 *
 * <p>只处理本模块明确知道的五类；其余异常仍然交给 Spring 默认处理（500 + 日志），
 * 不做"所有异常一律 200"这种更糟糕的兜底。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 资源不存在 → 404。 */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ResourceNotFoundException e) {
        return body(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** 参数不合法（空编码、超长名字等）→ 400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException e) {
        return body(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /**
     * 唯一键冲突 → 409。
     *
     * <p>必须排在 {@link DataIntegrityViolationException} 前面：它是后者的子类，
     * 顺序反了就会被 400 抢走，"重复创建"变成"参数错误"。
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, Object>> handleDuplicate(DuplicateKeyException e) {
        return body(HttpStatus.CONFLICT, "记录已存在，不能重复创建");
    }

    /** 其余完整性约束（字段超长、非空约束）→ 400，并把数据库原话带上，方便定位是哪一列。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleIntegrity(DataIntegrityViolationException e) {
        log.warn("数据完整性校验失败", e);
        String message = e.getMostSpecificCause().getMessage();
        return body(HttpStatus.BAD_REQUEST, message == null ? "数据不满足约束" : message);
    }

    /**
     * 业务执行到一半失败 → 500。
     *
     * <p>这类异常（例如跨库写入的第二段失败）已经由切面回滚干净，客户端要做的是"整单重试"，
     * 所以固定话术、不回传内部细节。这里显式接住还有一个原因：MockMvc 不会像 Servlet 容器那样
     * 把未处理异常翻成 500，它会原样抛 {@code ServletException}——接口契约在测试和线上不一致，
     * 只能靠这一层把状态码统一。
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalState(IllegalStateException e) {
        log.error("业务执行失败，已按事务边界回滚", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "处理失败，相关写入已全部回滚，请整单重试");
    }

    private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        return ResponseEntity.status(status).body(body);
    }
}