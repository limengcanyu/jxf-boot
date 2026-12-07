package org.asura.completablefuture.common.exception;

/**
 * 异步任务超时。单列一个类型，调用方可以只对超时做降级。
 */
public class AsyncTimeoutException extends AsyncTaskException {

    public AsyncTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
