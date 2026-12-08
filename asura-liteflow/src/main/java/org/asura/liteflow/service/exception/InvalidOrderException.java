package org.asura.liteflow.service.exception;

import org.springframework.http.HttpStatus;

/** 请求本身不合法：商品不存在、数量越界、优惠券不认识。 */
public class InvalidOrderException extends OrderFlowException {

    public InvalidOrderException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
