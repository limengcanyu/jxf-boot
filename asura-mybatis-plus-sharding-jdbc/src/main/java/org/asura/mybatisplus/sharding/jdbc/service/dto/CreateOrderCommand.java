package org.asura.mybatisplus.sharding.jdbc.service.dto;

import java.math.BigDecimal;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;

/**
 * 下单命令。{@code userId} 是分库键，{@code orderNo} 是业务唯一键。
 *
 * <p>金额上限与物理列 {@code amount DECIMAL(12,2)} 对齐：10 位整数 + 2 位小数。
 * 以前不校验，{@code 999999999999.99} 会一路走到 MySQL 才报 {@code Out of range value for column 'amount'}，
 * 对外是 500——而这是调用方自己就能改的输入。</p>
 *
 * <p>{@code orderNo} 在这里就去掉首尾空白，而不是留给上层：它是业务唯一键，
 * {@code " NO-1 "} 与 {@code "NO-1"} 是两条不同的字符串，会占两个 {@code uk_t_order_*_order_no}。
 * {@code @NotBlank} 只拦"全空白"，拦不住"首尾带空格"，客户端多打一个空格就下了两单。
 * 放在 record 的紧凑构造器里，是因为它是所有调用方（HTTP、测试、内部 API）唯一的必经点，
 * 归一化之后这个值对象就不再有"带空格的单号"这种形态。</p>
 */
public record CreateOrderCommand(String orderNo, Long userId, BigDecimal amount) {

    public CreateOrderCommand {
        // 紧凑构造器里给参数赋值 = 改写最终落库的值（record 字段仍不可变）
        String trimmedOrderNo = orderNo == null ? null : orderNo.trim();
        if (trimmedOrderNo == null || trimmedOrderNo.isEmpty()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        orderNo = trimmedOrderNo;
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId 必须为正数");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount 必须大于 0");
        }
        if (amount.compareTo(Order.AMOUNT_LIMIT) >= 0) {
            throw new IllegalArgumentException("amount 超出范围：最多 10 位整数 + 2 位小数，收到的是 " + amount.toPlainString());
        }
    }
}
