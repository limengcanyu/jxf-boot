package org.asura.completablefuture.common.exception;

/**
 * 异步任务失败。永远带上原始 cause，调用方才能拿到真实堆栈。
 */
public class AsyncTaskException extends RuntimeException {

    public AsyncTaskException(String message, Throwable cause) {
        super(message, cause);
    }
}
