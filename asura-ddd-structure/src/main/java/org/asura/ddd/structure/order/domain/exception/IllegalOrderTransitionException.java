package org.asura.ddd.structure.order.domain.exception;

import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.shared.exception.ConflictException;

/**
 * 订单状态不允许这次迁移，409。
 * <p>
 * 信息里带"当前状态 → 目标状态"：这是排查线上工单时最先被问的东西。
 */
public class IllegalOrderTransitionException extends ConflictException {

    public IllegalOrderTransitionException(OrderStatus current, OrderStatus target) {
        super("订单当前为 %s（%s），无法变更为 %s（%s）".formatted(
                current.name(), current.description(), target.name(), target.description()));
    }

    @Override
    public String title() {
        return "当前状态不允许该操作";
    }
}
