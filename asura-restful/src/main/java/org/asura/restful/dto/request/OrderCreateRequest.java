package org.asura.restful.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "创建订单请求")
public class OrderCreateRequest {

    @NotBlank(message = "用户ID不能为空")
    @Schema(description = "用户ID", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
    private String userId;

    /** 上限按 DECIMAL(14,2) 收紧：原来只有 {@code @DecimalMin}，9.999 与 21 位整数都能存进"订单金额" */
    @NotNull(message = "订单金额不能为空")
    @DecimalMin(value = "0.01", message = "订单金额必须大于0")
    @Digits(integer = 12, fraction = 2, message = "订单金额最多 12 位整数、2 位小数")
    @Schema(description = "订单金额", example = "99.99", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal totalAmount;

    /** 原来没有长度上限，一条 10MB 的备注会被原样存进内存 */
    @Size(max = 200, message = "备注不能超过200字")
    @Schema(description = "备注", example = "加急订单")
    private String remark;
}
