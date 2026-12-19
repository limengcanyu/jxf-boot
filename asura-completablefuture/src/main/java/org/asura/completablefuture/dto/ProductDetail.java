package org.asura.completablefuture.dto;

import java.util.List;

/**
 * 商品详情聚合结果。三块数据来自三个下游，{@code costMillis} 是本次聚合的实际耗时。
 *
 * @param costMillis 聚合耗时，用来在演示里对比并行与串行的差别
 */
public record ProductDetail(Product product, Stock stock, List<Review> reviews, long costMillis) {
}
