package org.asura.elasticsearch.web.dto;

import java.util.List;

/**
 * 一条命中结果。
 *
 * @param product 命中文档
 * @param highlights 高亮片段，key 是字段名（如 name），value 是带 &lt;em&gt; 标签的片段
 * @param score 相关性得分；按价格等字段排序时 ES 不计算得分，这里会是 0
 */
public record ProductHit(ProductView product, List<String> highlights, float score) {
}