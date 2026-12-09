package org.asura.shardingsphere.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 唯一性冲突，映射 409。
 */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
