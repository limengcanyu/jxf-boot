package org.asura.guava;

/**
 * 限流拒绝。继承 RuntimeException，交给 @RestControllerAdvice 统一转成 429。
 *
 * <p>带上 {@code retryAfterSeconds}：调用方要靠它决定退避多久。固定写 1 秒的话，
 * 速率为 0.5/s 的接口在一秒后重试仍然会被拒，退避等于没退。
 */
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String message) {
        this(message, 1L);
    }

    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
