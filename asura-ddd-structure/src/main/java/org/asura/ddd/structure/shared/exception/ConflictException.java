package org.asura.ddd.structure.shared.exception;

/**
 * 与当前资源状态冲突，对应 409。
 * <p>
 * 重复用户名、库存不足、订单状态不允许这次流转、乐观锁版本过期，都属于这一类：
 * 请求本身合法，是"此刻的状态不允许"。
 */
public class ConflictException extends DomainException {

    public ConflictException(String message) {
        super(message);
    }

    @Override
    public String title() {
        return "请求与当前状态冲突";
    }
}
