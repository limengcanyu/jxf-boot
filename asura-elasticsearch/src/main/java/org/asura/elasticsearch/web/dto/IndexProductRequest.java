package org.asura.elasticsearch.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

/**
 * 建索引请求。
 *
 * <p>没让调用方传 id：ES 的 {@code _id} 一旦定下来就跟着文档走，由业务主键生成（这里用 UUID）
 * 比让前端随便传更稳；真要幂等，就用业务唯一键拼 id。</p>
 */
public record IndexProductRequest(
        @NotBlank String name,
        String description,
        @NotBlank String category,
        List<String> tags,
        // 用包装类型 + @NotNull：写成 primitive double 时，漏传 price 会被 Jackson 按
        // “Cannot map null into type double” 拒掉（Boot 4 默认开 FAIL_ON_NULL_FOR_PRIMITIVES），
        // 提示是解析错误而不是“price 不能为空”，前端看不出缺哪个字段
        @NotNull(message = "价格不能为空")
        @DecimalMin(value = "0.0", message = "价格不能为负") Double price,
        @NotNull(message = "库存不能为空")
        @PositiveOrZero(message = "库存不能为负") Integer stock) {
}