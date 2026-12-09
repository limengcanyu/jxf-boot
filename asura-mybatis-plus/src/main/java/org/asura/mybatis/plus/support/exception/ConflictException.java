package org.asura.mybatis.plus.support.exception;

/** 当前状态与请求冲突（唯一键、版本、状态机），409。 */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(message);
    }
}
