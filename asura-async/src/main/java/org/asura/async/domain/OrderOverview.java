package org.asura.async.domain;

/**
 * 订单概览：三个下游并行取数后聚合的结果。
 */
public record OrderOverview(String orderNo, CustomerInfo customer, StockLevel stock,
                            ShippingStatus shipping, long costMillis) {
}
