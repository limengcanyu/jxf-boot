package org.asura.arthas.web.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/**
 * 报价请求。必须 {@code @Valid} 标在集合元素上，否则行内的约束不会被执行——
 * 只写 {@code @NotEmpty} 时，"数量 0"能一路走到领域层才炸。
 */
public record QuoteRequest(

        @NotEmpty(message = "lines 不能为空")
        @Valid
        List<QuoteLineRequest> lines) {
}
