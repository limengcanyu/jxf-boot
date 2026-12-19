package org.asura.jackson.exception;

import org.asura.jackson.dto.ApiErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.regex.Pattern;

/**
 * 报文读不出来时给出可读的 400。
 *
 * <p>不处理时 Jackson 的原始消息会把这些东西一路带给调用方：完全限定类名
 * （{@code org.asura.jackson.dto.Person["date"]}）、字节偏移、{@code StreamReadFeature} 之类的内部开关名；
 * 请求体为空时甚至会把 controller 的完整方法签名（含包名和参数类型）打在 message 里。
 * 这些对排查没用，对外则是实现细节泄露。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** " at [Source: ...]" 起的所有内容，含其后的解析位置与引用链 */
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\s*at \\[Source:.*$", Pattern.DOTALL);

    /** Jackson 把根因包在 "(error: ...)" 里，外面的描述是重复的 */
    private static final Pattern WRAPPED_ERROR = Pattern.compile("^.*?\\(error: (.*)\\)$", Pattern.DOTALL);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", readableReason(e)));
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        // getMostSpecificCause() 不会返回 null：没有 cause 时它返回异常自身（NestedExceptionUtils）
        String message = e.getMostSpecificCause().getMessage();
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
