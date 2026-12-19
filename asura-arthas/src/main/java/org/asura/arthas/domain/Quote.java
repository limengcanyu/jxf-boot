package org.asura.arthas.domain;

/**
 * 报价结果。{@code discountPercent} 一起返回，是为了让调用方能看到"为什么是这个价"，
 * 而不是只拿到一个总价去反推。
 */
public record Quote(Money subtotal, int discountPercent, Money total, int itemCount) {
}
