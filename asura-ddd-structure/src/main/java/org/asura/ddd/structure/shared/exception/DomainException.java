package org.asura.ddd.structure.shared.exception;

/**
 * 领域异常基类。
 * <p>
 * 领域层不抛 {@code IllegalArgumentException}/{@code IllegalStateException}：
 * 那两个是 JDK 的通用错误，Web 层无法据此区分"参数不合法"和"业务规则不允许"，
 * 只能靠猜。继承本类的异常由 {@code ApiExceptionHandler} 翻译成确定的 HTTP 状态码。
 */
public abstract class DomainException extends RuntimeException {

    protected DomainException(String message) {
        super(message);
    }
}
