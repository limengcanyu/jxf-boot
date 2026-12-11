package org.asura.tree.exception;

import org.asura.tree.dto.ApiErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.regex.Pattern;

/**
 * 请求体读不出来时给出可读的 400。
 *
 * <p>不处理时 Jackson 的原始消息会带上完全限定类名、字节偏移和 {@code StreamReadFeature} 这类内部开关名，
 * 空 body 时甚至会把 controller 的完整方法签名打在 message 里。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** " at [Source: ...]" 起的所有内容，含其后的解析位置与引用链 */
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\s*at \\[Source:.*$", Pattern.DOTALL);

    /** Jackson 把根因包在 "(error: ...)" 里，外层描述是重复的 */
    private static final Pattern WRAPPED_ERROR = Pattern.compile("^.*?\\(error: (.*)\\)$", Pattern.DOTALL);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", readableReason(e)));
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        Throwable cause = e.getMostSpecificCause();
        String message = cause == null ? null : cause.getMessage();
        if (message == null || message.isBlank()) {
            return "请求体不能为空或格式不合法";
        }
        if (message.startsWith("Required request body is missing")) {
            return "请求体不能为空";
        }

        String cleaned = SOURCE_LOCATION.matcher(message).replaceAll("");
        cleaned = WRAPPED_ERROR.matcher(cleaned).replaceAll("$1");
        cleaned = cleaned.trim();
        return cleaned.isEmpty() ? "报文格式不合法" : cleaned;
    }
}
