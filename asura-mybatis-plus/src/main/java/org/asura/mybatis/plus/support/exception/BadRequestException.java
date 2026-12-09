package org.asura.mybatis.plus.support.exception;

/** 请求内容不合法，400。 */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(message);
    }
}
