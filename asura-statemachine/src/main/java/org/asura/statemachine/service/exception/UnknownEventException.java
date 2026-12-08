package org.asura.statemachine.service.exception;

import org.springframework.http.HttpStatus;

public class UnknownEventException extends OrderException {

    public UnknownEventException(String event) {
        super(HttpStatus.BAD_REQUEST, "未知事件：" + event);
    }
}