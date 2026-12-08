package org.asura.ddd.structure.inventory.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 补货请求。 */
public record RestockRequest(@NotNull(message = "补货数量不能为空")
                             @Positive(message = "补货数量必须为正数") Integer amount) {
}
