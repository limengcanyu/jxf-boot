package org.asura.mybatisplus.druid.multi.datasource.service.dto;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;

/**
 * 下单命令。金额不由调用方提供，由订单行算出。
 *
 * <p>{@code orderNo} 在这里去掉首尾空白再落库：它是业务唯一键（{@code uk_t_order_order_no}），
 * {@code " SO-1 "} 与 {@code "SO-1"} 是两条不同的字符串，唯一索引会把同一张单判成两张。
 * {@code @NotBlank} 只拦"全空白"，拦不住"首尾带空格"。值对象是所有调用方唯一的必经点，
 * 归一化之后它就不再有"带空格的单号"这种形态。只去首尾空白，不做大小写折叠——那是业务规则。
 */
public record CreateOrderCommand(String orderNo, Long userId, Long companyId, List<OrderItem> items) {

    public CreateOrderCommand {
        // 紧凑构造器里给参数赋值 = 改写最终落库的值（record 字段仍不可变）
        String trimmedOrderNo = orderNo == null ? null : orderNo.trim();
        if (trimmedOrderNo == null || trimmedOrderNo.isEmpty()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        orderNo = trimmedOrderNo;
        if (userId == null || companyId == null) {
            throw new IllegalArgumentException("userId 与 companyId 不能为空");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("items 不能为空");
        }
        items = List.copyOf(items);
    }
}
