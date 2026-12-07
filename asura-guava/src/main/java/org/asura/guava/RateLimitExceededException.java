package org.asura.guava;

/**
 * 限流拒绝。继承 RuntimeException，交给 @RestControllerAdvice 统一转成 429。
 */
public class RateLimitExceededException extends RuntimeException {

    public RateLimitExceededException(String message) {
        super(message);
    }
}
