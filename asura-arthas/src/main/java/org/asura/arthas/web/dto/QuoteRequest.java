package org.asura.arthas.web.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * 报价请求。必须 {@code @Valid} 标在集合元素上，否则行内的约束不会被执行——
 * 只写 {@code @NotEmpty} 时，"数量 0"能一路走到领域层才炸。
 *
 * <p>元素上还要有 {@code @NotNull}：级联校验会跳过 {@code null} 元素，{@code {"lines":[null]}}
 * 于是能穿过校验、在 {@code OrderController} 里拆包时 NPE，最后被兜底成 500。
 */
public record QuoteRequest(

        @NotEmpty(message = "lines 不能为空")
        List<@NotNull(message = "订单行不能为空") @Valid QuoteLineRequest> lines) {
}