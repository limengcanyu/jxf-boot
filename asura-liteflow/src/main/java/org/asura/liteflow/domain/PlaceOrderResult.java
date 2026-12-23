package org.asura.liteflow.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * 下单结果：金额三元组 + 实际走过的节点，便于调用方核对"这条链到底跑了哪几个组件"。
 * <p>
 * {@code bypassFailures} 是支付之后那些旁路动作（通知、审计）失败了的节点 id。订单已经成立、
 * 钱已经收了，所以这些失败不改 HTTP 状态；但一定要回传给调用方，否则只有服务器日志知道
 * "通知没发出去"，对账方拿到 200 会以为一切正常。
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
        List<String> bypassFailures,
        long costMillis) {
}