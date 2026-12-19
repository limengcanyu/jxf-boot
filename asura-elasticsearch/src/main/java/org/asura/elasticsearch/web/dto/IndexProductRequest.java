package org.asura.elasticsearch.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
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
        @DecimalMin(value = "0.0", message = "价格不能为负") double price,
        @PositiveOrZero int stock) {
}