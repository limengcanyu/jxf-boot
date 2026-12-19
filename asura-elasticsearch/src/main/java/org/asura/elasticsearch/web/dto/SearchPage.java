package org.asura.elasticsearch.web.dto;

import java.util.List;

/**
 * 分页结果。
 *
 * @param content 当前页数据
 * @param total 命中总数（{@code track_total_hits=true} 才准；默认 10000 条以上只返回下界）
 * @param page 当前页，从 0 开始
 * @param size 每页条数
 */
public record SearchPage<T>(List<T> content, long total, int page, int size) {
}