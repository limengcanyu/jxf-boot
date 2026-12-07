package org.asura.rabbitmq.domain;

import java.math.BigDecimal;

/**
 * 订单（示例用内存存储，生产换数据库并加乐观锁）。
 *
 * @param id       订单号
 * @param itemName 商品名
 * @param quantity 数量
 * @param amount   金额
 * @param status   当前状态
 */
public record Order(String id, String itemName, int quantity, BigDecimal amount, OrderStatus status) {

    public Order withStatus(OrderStatus newStatus) {
        return new Order(id, itemName, quantity, amount, newStatus);
    }
}
