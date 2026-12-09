package org.asura.database.support.exception;

import org.springframework.http.HttpStatus;

/**
 * 唯一约束冲突，映射 409。
 */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
