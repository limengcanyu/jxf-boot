package org.asura.ddd.structure.inventory.api;

import java.math.BigDecimal;

/**
 * 库存模块对订单模块暴露的能力。
 * <p>
 * 四个方法都只吃标量、只吐标量或快照，不把 {@code Inventory} 聚合交出去：
 * 订单模块没有资格直接调用库存的领域方法。
 */
public interface InventoryApi {

    /** 查商品快照（名称 + 单价），下单时用来生成订单行。 */
    ProductSnapshot requireProduct(String productId);

    /** 占用库存，不足时抛 {@code InsufficientStockException}。 */
    void reserve(String productId, int quantity);

    /** 释放占用（订单取消）。 */
    void release(String productId, int quantity);

    /** 占用转真实扣减（订单发货）。 */
    void confirmShipment(String productId, int quantity);

    /**
     * 下单需要的商品信息。
     *
     * @param productId 商品 ID
     * @param name      商品名称
     * @param unitPrice 单价
     */
    record ProductSnapshot(String productId, String name, BigDecimal unitPrice) {
    }
}
