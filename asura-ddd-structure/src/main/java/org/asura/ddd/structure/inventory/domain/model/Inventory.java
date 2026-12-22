package org.asura.ddd.structure.inventory.domain.model;

import org.asura.ddd.structure.inventory.domain.exception.InsufficientStockException;
import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.math.BigDecimal;
import java.time.Instant;

import org.asura.ddd.structure.shared.time.DomainTime;
import java.util.UUID;

/**
 * 库存聚合根。
 * <p>
 * 用 {@code quantity}（实有）与 {@code reservedQuantity}（已占用）两个数表示库存，
 * 而不是一个"可用数量"：下单先占用、发货才真正扣减、取消要退回占用。
 * 只有一个数字时，取消订单就无法区分"该退给谁"。
 */
public class Inventory {

    private final String id;
    private final String productId;
    private final String productName;
    private final BigDecimal unitPrice;
    private final Instant createdAt;
    private int quantity;
    private int reservedQuantity;
    private Instant updatedAt;

    private Inventory(String id, String productId, String productName, BigDecimal unitPrice,
                      int quantity, int reservedQuantity, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.productId = productId;
        this.productName = productName;
        this.unitPrice = unitPrice;
        this.quantity = quantity;
        this.reservedQuantity = reservedQuantity;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Inventory create(String productId, String productName, BigDecimal unitPrice, int quantity) {
        if (productId == null || productId.isBlank()) {
            throw new BadRequestException("商品 ID 不能为空");
        }
        if (productName == null || productName.isBlank()) {
            throw new BadRequestException("商品名称不能为空");
        }
        if (unitPrice == null || unitPrice.signum() < 0) {
            throw new BadRequestException("单价不能为负数：" + unitPrice);
        }
        if (quantity < 0) {
            throw new BadRequestException("初始库存不能为负数：" + quantity);
        }
        Instant now = DomainTime.now();
        return new Inventory(UUID.randomUUID().toString(), productId, productName, unitPrice,
                quantity, 0, now, now);
    }

    public static Inventory reconstruct(String id, String productId, String productName, BigDecimal unitPrice,
                                        int quantity, int reservedQuantity, Instant createdAt, Instant updatedAt) {
        return new Inventory(id, productId, productName, unitPrice, quantity, reservedQuantity,
                createdAt, updatedAt);
    }

    /** 补货：增加实有库存，不影响已占用。 */
    public void restock(int amount) {
        requirePositive(amount);
        this.quantity += amount;
        this.updatedAt = DomainTime.now();
    }

    /** 占用库存（下单时调用）：可用量不够直接拒绝，不动任何数字。 */
    public void reserve(int amount) {
        requirePositive(amount);
        if (available() < amount) {
            throw new InsufficientStockException(productId, amount, available());
        }
        this.reservedQuantity += amount;
        this.updatedAt = DomainTime.now();
    }

    /** 释放占用（取消订单时调用）：把占用量退回去。 */
    public void release(int amount) {
        requirePositive(amount);
        if (reservedQuantity < amount) {
            throw new BadRequestException("释放数量超过已占用数量：已占用 " + reservedQuantity + "，请求 " + amount);
        }
        this.reservedQuantity -= amount;
        this.updatedAt = DomainTime.now();
    }

    /** 确认发出（发货时调用）：占用转成真实扣减。 */
    public void confirmShipment(int amount) {
        requirePositive(amount);
        if (reservedQuantity < amount) {
            throw new BadRequestException("确认数量超过已占用数量：已占用 " + reservedQuantity + "，请求 " + amount);
        }
        this.reservedQuantity -= amount;
        this.quantity -= amount;
        this.updatedAt = DomainTime.now();
    }

    /** 可用量 = 实有 − 已占用。 */
    public int available() {
        return quantity - reservedQuantity;
    }

    private static void requirePositive(int amount) {
        if (amount <= 0) {
            throw new BadRequestException("数量必须为正数：" + amount);
        }
    }

    public String id() {
        return id;
    }

    public String productId() {
        return productId;
    }

    public String productName() {
        return productName;
    }

    public BigDecimal unitPrice() {
        return unitPrice;
    }

    public int quantity() {
        return quantity;
    }

    public int reservedQuantity() {
        return reservedQuantity;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
