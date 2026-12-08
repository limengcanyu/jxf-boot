package org.asura.liteflow.service.exception;

import org.springframework.http.HttpStatus;

public class InsufficientStockException extends OrderFlowException {

    private final String skuId;
    private final int required;
    private final int available;

    public InsufficientStockException(String skuId, int required, int available) {
        super(HttpStatus.CONFLICT, "库存不足：sku=" + skuId + " 需要 " + required + "，可用 " + available);
        this.skuId = skuId;
        this.required = required;
        this.available = available;
    }

    public String getSkuId() {
        return skuId;
    }

    public int getRequired() {
        return required;
    }

    public int getAvailable() {
        return available;
    }
}
