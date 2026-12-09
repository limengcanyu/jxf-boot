package org.asura.shardingsphere.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 目标不存在，映射 404。
 */
public class ResourceNotFoundException extends ApiException {

    public ResourceNotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
