package org.asura.mybatis.plus.support.exception;

/** 目标不存在，404。 */
public class ResourceNotFoundException extends ApiException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
