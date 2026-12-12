package org.asura.completablefuture.dto;

/** 库存信息，来自库存服务。 */
public record Stock(Long productId, int available) {
}
