package org.asura.restful.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Schema(description = "订单响应")
public record OrderResponse(
        @Schema(description = "订单ID") String id,
        @Schema(description = "用户ID") String userId,
        @Schema(description = "订单号") String orderNo,
        @Schema(description = "订单金额") BigDecimal totalAmount,
        @Schema(description = "订单状态") Integer status,
        @Schema(description = "状态描述") String statusDesc,
        @Schema(description = "备注") String remark,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "创建时间") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "更新时间") LocalDateTime updatedAt) {
}
