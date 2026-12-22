package org.asura.statemachine.exception;

import org.springframework.http.HttpStatus;

public class UnknownEventException extends OrderException {

    public UnknownEventException(String event) {
        super(HttpStatus.BAD_REQUEST, "未知事件：" + event);
    }

    @Override
    public String getTitle() {
        return "未知事件";
    }
}