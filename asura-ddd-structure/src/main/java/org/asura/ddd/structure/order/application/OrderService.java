package org.asura.ddd.structure.order.application;

import org.asura.ddd.structure.inventory.api.InventoryApi;
import org.asura.ddd.structure.order.application.dto.PlaceOrderCommand;
import org.asura.ddd.structure.order.domain.exception.OrderNotFoundException;
import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.repository.OrderRepository;
import org.asura.ddd.structure.shared.model.PageResult;
import org.asura.ddd.structure.user.api.UserApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单应用服务：唯一负责"跨模块协作 + 事务边界"的地方。
 * <p>
 * 下单在一个事务里完成四步：校验用户可用 → 从库存取商品快照 → 建订单 → 占用库存。
 * 任何一步失败都整体回滚，不会出现"订单建了但库存没锁住"。
 * <p>
 * 发货时把库存的"占用"转成"真实扣减"，取消时把占用退回——这两个动作放在这里而不是
 * 聚合里，是因为它们要跨模块调用，属于用例编排而不是领域规则。
 */
@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserApi userApi;
    private final InventoryApi inventoryApi;

    public OrderService(OrderRepository orderRepository, UserApi userApi, InventoryApi inventoryApi) {
        this.orderRepository = orderRepository;
        this.userApi = userApi;
        this.inventoryApi = inventoryApi;
    }

    @Transactional
    public Order place(PlaceOrderCommand command) {
        userApi.requireActive(command.userId());

        var items = command.lines().stream()
                .map(line -> {
                    InventoryApi.ProductSnapshot product = inventoryApi.requireProduct(line.productId());
                    return OrderItem.create(product.productId(), product.name(), product.unitPrice(), line.quantity());
                })
                .toList();

        Order order = Order.place(command.userId(), command.shippingAddress(), items);
        order.items().forEach(item -> inventoryApi.reserve(item.productId(), item.quantity()));
        return orderRepository.save(order);
    }

    @Transactional
    public Order confirm(String orderId) {
        Order order = require(orderId);
        order.confirm();
        return orderRepository.save(order);
    }

    @Transactional
    public Order pay(String orderId) {
        Order order = require(orderId);
        order.pay();
        return orderRepository.save(order);
    }

    @Transactional
    public Order ship(String orderId) {
        Order order = require(orderId);
        order.ship();
        order.stockReleases().forEach(release ->
                inventoryApi.confirmShipment(release.productId(), release.quantity()));
        return orderRepository.save(order);
    }

    @Transactional
    public Order complete(String orderId) {
        Order order = require(orderId);
        order.complete();
        return orderRepository.save(order);
    }

    @Transactional
    public Order cancel(String orderId) {
        Order order = require(orderId);
        order.cancel();
        order.stockReleases().forEach(release ->
                inventoryApi.release(release.productId(), release.quantity()));
        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public Order require(String orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    @Transactional(readOnly = true)
    public PageResult<Order> search(String userId, OrderStatus status, int page, int size) {
        return orderRepository.search(userId, status, page, size);
    }
}
