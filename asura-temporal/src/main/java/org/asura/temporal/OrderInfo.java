package org.asura.temporal;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("order_info")
public class OrderInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderId;
    private Double amount;

    @TableField("`status`")
    private String status; // 如: CREATED, PAYMENT_SUCCESS, RISK_PENDING, SUCCESS, FAILED

    private String reason; // 失败原因

    // 没有 MetaObjectHandler 时 fill 不会生效，时间由 service 显式赋值（DDL 里也有默认值兜底）
    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
