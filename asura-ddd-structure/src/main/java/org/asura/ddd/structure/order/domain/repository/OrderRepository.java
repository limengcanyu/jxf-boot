package org.asura.ddd.structure.order.domain.repository;

import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.shared.model.PageResult;

import java.util.Optional;

public interface OrderRepository {

    Optional<Order> findById(String id);

    /** 新增或更新（含订单行）。 */
    Order save(Order order);

    /** 按用户与状态分页；两个条件都可为空。 */
    PageResult<Order> search(String userId, OrderStatus status, int page, int size);
}
