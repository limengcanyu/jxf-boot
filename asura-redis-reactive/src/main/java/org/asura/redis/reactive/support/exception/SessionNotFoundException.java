package org.asura.redis.reactive.support.exception;

/** 会话不存在或已过期。 */
public class SessionNotFoundException extends RuntimeException {

    public SessionNotFoundException(String userId) {
        super("会话不存在或已过期: " + userId);
    }
}
