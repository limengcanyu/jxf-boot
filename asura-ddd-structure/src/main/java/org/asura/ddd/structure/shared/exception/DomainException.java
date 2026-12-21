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

    /**
     * 面向调用方的标题（problem+json 的 {@code title}）。
     *
     * <p>放在异常上而不是 Web 层按类型列表里：标题是业务语义的一部分——"库存不足"和
     * "订单状态不允许这次流转"都是 409，但调用方看到的标题必须不同。按状态码配标题，
     * 就只能让这三个 409 共用一句话，出现"标题说状态不允许，detail 说库存不够"的矛盾。
     */
    public String title() {
        return "业务规则拒绝";
    }
}
