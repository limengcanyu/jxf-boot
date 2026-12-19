package org.asura.liteflow.web.dto;

import org.asura.liteflow.domain.PlaceOrderResult;

import java.math.BigDecimal;
import java.util.List;

/**
 * 下单结果视图。{@code executedNodes} 是对外暴露的执行轨迹，调流程时第一时间能看出走了哪条分支。
 */
public record PlaceOrderView(
        String orderNo,
        String skuId,
        String skuName,
        int quantity,
        BigDecimal originalAmount,
        BigDecimal discountAmount,
        BigDecimal payableAmount,
        List<String> executedNodes,
        long costMillis) {

    public static PlaceOrderView from(PlaceOrderResult result) {
        return new PlaceOrderView(
                result.orderNo(),
                result.skuId(),
                result.skuName(),
                result.quantity(),
                result.originalAmount(),
                result.discountAmount(),
                result.payableAmount(),
                result.executedNodes(),
                result.costMillis());
    }
}
