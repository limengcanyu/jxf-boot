package org.asura.completablefuture.dto;

/** 商品基本信息，来自商品服务。 */
public record Product(Long id, String name, int price) {
}
