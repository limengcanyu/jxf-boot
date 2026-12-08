package org.asura.async.domain;

public record StockLevel(String skuId, int available, String tenantSeen, String workerThread) {
}
