package org.asura.multi.datasource.transaction.exception;

/**
 * 要操作的资源不存在。
 *
 * <p>原来 {@code rename} 对不存在的编码直接抛 {@link IllegalArgumentException}，HTTP 层既没有异常处理、
 * 也没有语义区分，最终一律 500——调用方没法区分"参数写错了"和"这条数据根本不存在"。
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}