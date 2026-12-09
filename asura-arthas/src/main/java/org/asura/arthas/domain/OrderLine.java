package org.asura.arthas.domain;

/**
 * 一行订单：商品 + 单价 + 数量。
 *
 * <p>校验在构造里，所以"数量 0"这种错误在读入阶段就变成 {@code IllegalArgumentException}，
 * 由 {@code ApiExceptionHandler} 统一翻成 400，而不是在计算中间算出个 0 元订单。
 */
public record OrderLine(String sku, Money unitPrice, int quantity) {

    public OrderLine {
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("sku 不能为空");
        }
        if (unitPrice == null) {
            throw new IllegalArgumentException("unitPrice 不能为空");
        }
        if (quantity < 1) {
            throw new IllegalArgumentException("数量必须大于 0，实际：" + quantity);
        }
    }

    public Money amount() {
        return unitPrice.times(quantity);
    }
}
