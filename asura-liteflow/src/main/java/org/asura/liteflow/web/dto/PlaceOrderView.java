package org.asura.liteflow.web.dto;

import org.asura.liteflow.domain.PlaceOrderResult;

import java.math.BigDecimal;
import java.util.List;

/**
 * 下单结果视图。{@code executedNodes} 是对外暴露的执行轨迹，调流程时第一时间能看出走了哪条分支；
 * {@code bypassFailures} 列出"成单之后才失败"的旁路节点（通知/审计），非空即表示需要补发或重试。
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
        List<String> bypassFailures,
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
                result.bypassFailures(),
                result.costMillis());
    }
}
