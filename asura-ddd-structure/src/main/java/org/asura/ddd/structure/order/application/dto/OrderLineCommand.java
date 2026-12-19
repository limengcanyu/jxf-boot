package org.asura.ddd.structure.order.application.dto;

/** 下单命令里的一行：只要商品与数量，单价与名称由库存模块提供。 */
public record OrderLineCommand(String productId, int quantity) {
}
