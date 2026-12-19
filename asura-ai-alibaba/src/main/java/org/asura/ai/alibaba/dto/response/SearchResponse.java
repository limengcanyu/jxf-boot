package org.asura.ai.alibaba.dto.response;

import java.util.List;

/**
 * 检索结果。
 *
 * <p>带 {@code score}，这样"查询真的参与了排序"是可见的。原来只返回文本列表，
 * 换任何一个 query 结果都一样，从响应上根本看不出来。
 *
 * @param query  查询文本
 * @param topK   请求的条数
 * @param count  实际返回条数
 * @param results 命中列表，按相似度降序
 */
public record SearchResponse(String query, int topK, int count, List<Hit> results) {

    /**
     * @param id      文档 ID
     * @param content 原文
     * @param score   余弦相似度
     */
    public record Hit(String id, String content, double score) {
    }
}
