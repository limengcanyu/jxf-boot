package org.asura.liteflow.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * 下单结果：金额三元组 + 实际走过的节点，便于调用方核对"这条链到底跑了哪几个组件"。
 */
public record PlaceOrderResult(
        String orderNo,
        String skuId,
        String skuName,
        int quantity,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal payableAmount,
        List<String> executedNodes,
        long costMillis) {
}