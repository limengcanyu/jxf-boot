package org.asura.redis.reactive.web;

import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(SessionNotFoundException.class)
    public ProblemDetail onSessionNotFound(SessionNotFoundException error) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
        detail.setTitle("会话不存在");
        detail.setProperty("code", "SESSION_NOT_FOUND");
        return detail;
    }

    /**
     * Redis 里的值反序列化不回来（不是 JSON、是别的类型、旧格式）。
     *
     * <p>这是<b>数据</b>的问题，不是请求的问题，所以不能混进 400；但也不能让它走默认的
     * 白板 500——两边都拿不到任何线索。给一个 500 + 明确 code，并在 detail 里写清恢复方式。
     * 会话这一类"可再生"的数据在 {@code SessionService} 里已经提前翻成 404 了，
     * 走到这里的是榜单、资料这类"删了会丢业务含义"的 key，只能报错让人来看。</p>
     */
    @ExceptionHandler(SerializationException.class)
    public ProblemDetail onUnreadableRedisValue(SerializationException error) {
        log.warn("Redis 中的值无法反序列化", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Redis 中的值无法反序列化，通常是外部直接写入或旧版本格式；需要人工确认后清理该 key。原因: "
                        + error.getCause());
        detail.setTitle("数据无法解析");
        detail.setProperty("code", "DATA_UNREADABLE");
        return detail;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail onInvalidArgument(IllegalArgumentException error) {
        log.debug("请求参数不合法", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
        detail.setTitle("请求参数不合法");
        detail.setProperty("code", "INVALID_ARGUMENT");
        return detail;
    }
}
