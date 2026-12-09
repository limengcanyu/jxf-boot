package org.asura.webflux.web;

import org.asura.webflux.support.exception.RoomNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一错误体。
 *
 * <p>WebFlux 上 {@code @RestControllerAdvice} 的用法与 MVC 一模一样，
 * 返回 {@code ProblemDetail} 即可得到 RFC 9457 结构，不用自己拼错误 JSON。</p>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(RoomNotFoundException.class)
    public ProblemDetail onRoomNotFound(RoomNotFoundException error) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
        detail.setTitle("机房不存在");
        detail.setProperty("code", "ROOM_NOT_FOUND");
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
