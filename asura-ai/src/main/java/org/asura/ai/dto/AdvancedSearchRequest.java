package org.asura.ai.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AdvancedSearchRequest {
    private String keyword;

    /**
     * 分类 ID。类型必须与 {@code Document.categoryId}（varchar）一致：
     * 早先是 Long，拼出来的条件成了 {@code category_id = 123}，PostgreSQL 遇到
     * {@code character varying = bigint} 不给隐式转换，直接报算子不存在。
     * 前端传 {@code 123} 或 {@code "123"} 都能收下。
     */
    private String categoryId;
    private String author;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
}
