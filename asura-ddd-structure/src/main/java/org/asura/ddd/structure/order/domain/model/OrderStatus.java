package org.asura.ddd.structure.order.domain.model;

/**
 * 订单状态。
 * <p>
 * 允许的迁移写在 {@link Order} 里而不是枚举里：迁移条件往往还要看别的字段
 * （例如"取消前要先判断库存是否已发出"），塞进枚举迟早要反过来依赖聚合。
 */
public enum OrderStatus {

    PENDING("待确认"),
    CONFIRMED("已确认"),
    PAID("已支付"),
    SHIPPED("已发货"),
    COMPLETED("已完成"),
    CANCELLED("已取消");

    private final String description;

    OrderStatus(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }
}
