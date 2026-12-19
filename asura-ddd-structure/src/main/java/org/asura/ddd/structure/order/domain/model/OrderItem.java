package org.asura.ddd.structure.order.domain.model;

import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * 订单行。
 * <p>
 * 单价与商品名在下单那一刻从库存模块"拍"进订单：之后商品调价不改历史订单，
 * 这是订单类系统必须守住的事实性数据。
 */
public record OrderItem(String id, String productId, String productName, BigDecimal unitPrice, int quantity) {

    public OrderItem {
        if (productId == null || productId.isBlank()) {
            throw new BadRequestException("订单行的商品 ID 不能为空");
        }
        if (productName == null || productName.isBlank()) {
            throw new BadRequestException("订单行的商品名称不能为空");
        }
        if (unitPrice == null || unitPrice.signum() < 0) {
            throw new BadRequestException("订单行单价不能为负数：" + unitPrice);
        }
        if (quantity <= 0) {
            throw new BadRequestException("订单行数量必须为正数：" + quantity);
        }
    }

    public static OrderItem create(String productId, String productName, BigDecimal unitPrice, int quantity) {
        return new OrderItem(UUID.randomUUID().toString(), productId, productName, unitPrice, quantity);
    }

    public static OrderItem reconstruct(String id, String productId, String productName,
                                        BigDecimal unitPrice, int quantity) {
        return new OrderItem(id, productId, productName, unitPrice, quantity);
    }

    /** 小计 = 单价 × 数量。 */
    public BigDecimal subtotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
