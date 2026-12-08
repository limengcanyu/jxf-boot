package org.asura.statemachine.service.exception;

import org.springframework.http.HttpStatus;

public class DuplicateOrderNoException extends OrderException {

    public DuplicateOrderNoException(String orderNo) {
        super(HttpStatus.CONFLICT, "订单号已存在：" + orderNo);
    }
}