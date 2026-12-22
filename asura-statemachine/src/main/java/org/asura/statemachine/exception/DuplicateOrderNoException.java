package org.asura.statemachine.exception;

import org.springframework.http.HttpStatus;

public class DuplicateOrderNoException extends OrderException {

    public DuplicateOrderNoException(String orderNo) {
        super(HttpStatus.CONFLICT, "订单号已存在：" + orderNo);
    }

    @Override
    public String getTitle() {
        return "订单号已存在";
    }
}