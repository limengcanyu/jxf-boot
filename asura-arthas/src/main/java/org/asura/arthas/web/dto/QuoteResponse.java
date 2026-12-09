package org.asura.arthas.web.dto;

import org.asura.arthas.domain.Quote;

/**
 * 报价响应：分和元都给，前端不用自己除 100；折扣百分比单独给，方便展示"省了多少"。
 */
public record QuoteResponse(
        long subtotalCents,
        String subtotalYuan,
        int discountPercent,
        long totalCents,
        String totalYuan,
        int itemCount) {

    public static QuoteResponse from(Quote quote) {
        return new QuoteResponse(
                quote.subtotal().cents(),
                quote.subtotal().toYuan(),
                quote.discountPercent(),
                quote.total().cents(),
                quote.total().toYuan(),
                quote.itemCount());
    }
}
