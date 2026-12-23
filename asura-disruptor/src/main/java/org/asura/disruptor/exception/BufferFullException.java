package org.asura.disruptor.exception;

/**
 * 环形缓冲区写满了。
 *
 * <p>整改前发布端直接抛 JDK 的 {@link java.util.concurrent.RejectedExecutionException}，
 * controller 再 {@code catch} 这个具体类型转 429。问题是这个异常同时也被线程池、
 * {@code TaskExecutor} 各处使用，catch 的边界很容易慢慢扩大，把无关的拒绝也吞成 429。
 * 换成一个只有本模块抛的领域异常，语义边界就收在自己手里。
 */
public class BufferFullException extends RuntimeException {

    public BufferFullException(String message) {
        super(message);
    }

    /** 保留 Disruptor 的 {@code InsufficientCapacityException} 作 cause，排障时能看到是哪个环、多大。 */
    public BufferFullException(String message, Throwable cause) {
        super(message, cause);
    }
}